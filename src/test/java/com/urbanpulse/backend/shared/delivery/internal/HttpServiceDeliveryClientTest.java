package com.urbanpulse.backend.shared.delivery.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.DeliveryUnavailableException;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver.Reply;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * El cliente del canal de entrega contra un receptor simulado (spec shared/004, criterios 6 a 10). Sin contexto de
 * Spring: los registros de Resilience4j y Micrometer son los de verdad. Las esperas entre reintentos son de 50 ms,
 * salvo en el test del plazo total, que usa los tiempos de producción.
 */
@ExtendWith(OutputCaptureExtension.class)
class HttpServiceDeliveryClientTest {

    private static final String KEY = "clave-de-servicio-de-prueba";

    private FakeReceiver receiver;
    private final FailedEvents failedEvents = mock(FailedEvents.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void startReceiver() throws Exception {
        receiver = new FakeReceiver();
    }

    @AfterEach
    void stopReceiver() {
        receiver.close();
    }

    @Test
    void delivery_sendsTheEnvelopeWithTheServiceKeyAndANewRequestId(CapturedOutput output) {
        // given
        UUID incident = UUID.randomUUID();
        EventEnvelope envelope = envelope(incident);

        // when
        DeliveryResult result = client(fast()).deliver("audit", envelope);

        // then: criterio 6
        assertThat(result).isEqualTo(new DeliveryResult(true, 201));
        FakeReceiver.Received request = receiver.received().get(0);
        assertThat(request.serviceKey()).isEqualTo(KEY);
        assertThat(request.contentType()).isEqualTo("application/json");
        assertThat(UUID.fromString(request.requestId())).isNotNull();
        assertThat(request.body()).contains("\"eventId\":\"" + envelope.eventId() + "\"",
                "\"type\":\"INCIDENT_VALIDATED\"", "\"version\":1", "\"incidentUuid\":\"" + incident + "\"",
                "\"actor\":{\"id\":7,\"role\":\"OPERATOR\",\"name\":\"Ana\"}", "\"fromStatus\":\"REPORTED\"");
        // el log lleva el eventId, nunca el incidentUuid ni la clave
        assertThat(output).contains(envelope.eventId().toString()).doesNotContain(incident.toString())
                .doesNotContain(KEY);
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 204})
    void anySuccessfulCode_isDelivered(int status) {
        receiver.replyAlways(Reply.status(status));

        assertThat(client(fast()).deliver("audit", envelope(null))).isEqualTo(new DeliveryResult(true, status));
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 404, 409, 422})
    void permanentFailure_isRecordedOnceAndEndsNormally(int status) {
        // given
        receiver.replyAlways(Reply.status(status));
        EventEnvelope envelope = envelope(null);

        // when
        DeliveryResult result = client(fast()).deliver("audit", envelope);

        // then: criterio 7, sin reintentar
        assertThat(result).isEqualTo(new DeliveryResult(false, status));
        assertThat(receiver.received()).hasSize(1);
        verify(failedEvents).record("audit", envelope, status);
        assertThat(meters.counter("sli_failed_events", "destination", "audit", "type", "INCIDENT_VALIDATED").count())
                .isEqualTo(1.0);
    }

    @Test
    void permanentFailure_whenItCannotBeRecorded_throwsSoThePublicationStaysPending() {
        // given
        receiver.replyAlways(Reply.status(422));
        doThrow(new IllegalStateException("base de datos caída")).when(failedEvents)
                .record(any(), any(), anyInt());

        // when / then: criterio 7, la publicación no se completa sin guardar el evento
        assertThatThrownBy(() -> client(fast()).deliver("audit", envelope(null)))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void rejectedServiceKey_throwsWithoutRetryingOrRecording(int status, CapturedOutput output) {
        // given
        receiver.replyAlways(Reply.status(status));

        // when / then: criterio 7
        assertThatThrownBy(() -> client(fast()).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(receiver.received()).hasSize(1);
        verify(failedEvents, never()).record(any(), any(), anyInt());
        assertThat(meters.counter("sli_outbox_auth_errors", "destination", "audit").count()).isEqualTo(1.0);
        assertThat(output).contains("AUDIT_SERVICE_KEY").doesNotContain(KEY);
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 429, 500, 503})
    void transientFailure_isRetriedThreeTimesAndThenThrows(int status) {
        // given
        receiver.replyAlways(Reply.status(status));

        // when / then: criterios 7 y 8
        assertThatThrownBy(() -> client(fast()).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(receiver.received()).hasSize(3);
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @Test
    void transientFailureFollowedBySuccess_isDeliveredOnTheSecondAttempt() {
        // given
        receiver.reply(Reply.status(503), Reply.status(201));

        // when / then
        assertThat(client(fast()).deliver("audit", envelope(null))).isEqualTo(new DeliveryResult(true, 201));
        assertThat(receiver.received()).hasSize(2);
    }

    @Test
    void droppedConnection_isTransient() {
        // given
        receiver.reply(Reply.drop(), Reply.status(201));

        // when / then
        assertThat(client(fast()).deliver("audit", envelope(null)).delivered()).isTrue();
        assertThat(receiver.received()).hasSize(2);
    }

    @Test
    void tooManyRequests_waitsForRetryAfter() {
        // given: criterio 8
        receiver.reply(Reply.withHeader(429, "Retry-After", "1"), Reply.status(201));

        // when
        client(fast()).deliver("audit", envelope(null));

        // then: la segunda petición llega un segundo después, no a los 50 ms
        long gap = receiver.received().get(1).atNanos() - receiver.received().get(0).atNanos();
        assertThat(Duration.ofNanos(gap)).isGreaterThanOrEqualTo(Duration.ofMillis(950));
    }

    @Test
    void slowReceiver_givesUpWithinTheTotalTimeoutAfterThreeAttempts() {
        // given: criterio 8 con los tiempos de producción (5 s por intento, 15 s en total)
        receiver.replyAlways(Reply.slow(201, Duration.ofSeconds(10)));
        long start = System.nanoTime();

        // when / then
        assertThatThrownBy(() -> client(production()).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class);
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        assertThat(took).isLessThan(Duration.ofMillis(15_500)).isGreaterThan(Duration.ofSeconds(10));
        assertThat(receiver.received()).hasSize(3);
    }

    @Test
    void transientFailures_openTheCircuitOfThatDestinationOnly() {
        // given: criterio 9
        HttpServiceDeliveryClient client = client(fast());
        receiver.replyAlways(Reply.status(503));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.deliver("audit", envelope(null)))
                    .isInstanceOf(DeliveryUnavailableException.class);
        }
        int callsBefore = receiver.received().size();

        // when / then: abierto, no llama al receptor
        assertThatThrownBy(() -> client.deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("circuito");
        assertThat(receiver.received()).hasSize(callsBefore);

        // and: el del otro destino sigue cerrado
        receiver.replyAlways(Reply.status(201));
        assertThat(client.deliver("external-data", envelope(null)).delivered()).isTrue();
    }

    @Test
    void permanentFailures_doNotOpenTheCircuit() {
        // given: criterio 9
        HttpServiceDeliveryClient client = client(fast());
        receiver.replyAlways(Reply.status(422));
        for (int i = 0; i < 5; i++) {
            client.deliver("audit", envelope(null));
        }

        // when / then: la sexta llega al receptor
        receiver.replyAlways(Reply.status(201));
        assertThat(client.deliver("audit", envelope(null)).delivered()).isTrue();
        assertThat(receiver.received()).hasSize(6);
    }

    @Test
    @Tag("regression")
    void laterDeliveries_retryAgainWithTheirOwnTotalTimeout() throws InterruptedException {
        // given: el mismo cliente (y sus registros de Resilience4j) para dos entregas separadas más que el plazo total
        HttpServiceDeliveryClient client = client(properties(destinations(), Duration.ofMillis(500),
                Duration.ofSeconds(1), Duration.ofMillis(50)));
        receiver.replyAlways(Reply.status(503));
        assertThatThrownBy(() -> client.deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(receiver.received()).hasSize(3);
        Thread.sleep(1_200);

        // when: la segunda entrega, ya fuera del plazo de la primera
        receiver.reply(Reply.status(503));
        receiver.replyAlways(Reply.status(201));

        // then: vuelve a reintentar, con su propio plazo, y se entrega en el segundo intento
        assertThat(client.deliver("audit", envelope(null)).delivered()).isTrue();
        assertThat(receiver.received()).hasSize(5);
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 307})
    @Tag("regression")
    void redirect_isAConfigurationErrorAndKeepsThePublicationPending(int status) {
        // given: una URL que redirige (por ejemplo, de http a https); el cliente no sigue redirecciones
        receiver.replyAlways(Reply.status(status));

        // when / then: no es un rechazo definitivo del receptor, así que nada va a failed_events
        assertThatThrownBy(() -> client(fast()).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class)
                .hasMessageContaining("URBANPULSE_DELIVERY_AUDIT_URL");
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @Test
    @Tag("regression")
    void malformedUrlOrKey_throwsUnavailableNamingTheVariableAndReleasesTheCircuit() {
        // given: una URL sin esquema y una clave con un salto de línea
        HttpServiceDeliveryClient badUrl = client(properties(Map.of("audit",
                new DeliveryProperties.Destination("audit-service:8080/internal", KEY)),
                Duration.ofSeconds(2), Duration.ofSeconds(15), Duration.ofMillis(50)));
        HttpServiceDeliveryClient badKey = client(properties(Map.of("audit",
                new DeliveryProperties.Destination(receiver.url(), "clave\ncon-salto")),
                Duration.ofSeconds(2), Duration.ofSeconds(15), Duration.ofMillis(50)));

        // when / then: 503 en vez de un error sin controlar, nombrando la variable y nunca la clave
        for (int i = 0; i < 6; i++) {
            assertThatThrownBy(() -> badUrl.deliver("audit", envelope(null)))
                    .isInstanceOf(DeliveryUnavailableException.class)
                    .hasMessageContaining("URBANPULSE_DELIVERY_AUDIT_URL");
        }
        assertThatThrownBy(() -> badKey.deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class)
                .hasMessageContaining("AUDIT_SERVICE_KEY").hasMessageNotContaining("con-salto");
        assertThat(receiver.received()).isEmpty();
    }

    @Test
    void destinationWithoutUrlOrKey_throwsNamingTheVariable() {
        // given: criterio 10
        DeliveryProperties noUrl = properties(Map.of("audit", new DeliveryProperties.Destination("", KEY)),
                Duration.ofSeconds(5), Duration.ofSeconds(15), Duration.ofMillis(50));
        DeliveryProperties noKey = properties(Map.of("audit", new DeliveryProperties.Destination(receiver.url(), " ")),
                Duration.ofSeconds(5), Duration.ofSeconds(15), Duration.ofMillis(50));

        // when / then
        assertThatThrownBy(() -> client(noUrl).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("URBANPULSE_DELIVERY_AUDIT_URL");
        assertThatThrownBy(() -> client(noKey).deliver("audit", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("AUDIT_SERVICE_KEY");
        assertThatThrownBy(() -> client(noKey).deliver("external-data", envelope(null)))
                .isInstanceOf(DeliveryUnavailableException.class)
                .hasMessageContaining("URBANPULSE_DELIVERY_EXTERNAL_DATA_URL");
        assertThat(receiver.received()).isEmpty();
    }

    private HttpServiceDeliveryClient client(DeliveryProperties properties) {
        return new HttpServiceDeliveryClient(properties, failedEvents, JsonMapper.builder().build(), meters,
                CircuitBreakerRegistry.ofDefaults(), RetryRegistry.ofDefaults());
    }

    private DeliveryProperties fast() {
        return properties(destinations(), Duration.ofSeconds(2), Duration.ofSeconds(15), Duration.ofMillis(50));
    }

    private DeliveryProperties production() {
        return properties(destinations(), Duration.ofSeconds(5), Duration.ofSeconds(15), Duration.ofMillis(500));
    }

    private Map<String, DeliveryProperties.Destination> destinations() {
        return Map.of("audit", new DeliveryProperties.Destination(receiver.url(), KEY),
                "external-data", new DeliveryProperties.Destination(receiver.url(), KEY));
    }

    private static DeliveryProperties properties(Map<String, DeliveryProperties.Destination> destinations,
                                                 Duration readTimeout, Duration totalTimeout, Duration initialWait) {
        return new DeliveryProperties(destinations, Duration.ofSeconds(2), readTimeout, totalTimeout,
                new DeliveryProperties.Retry(3, initialWait, 2, 0.25),
                new DeliveryProperties.CircuitBreaker(10, 5, 50, Duration.ofSeconds(10), 2), 262_144);
    }

    private static EventEnvelope envelope(UUID incident) {
        return new EventEnvelope(UUID.randomUUID(), "INCIDENT_VALIDATED", 1, Instant.parse("2026-12-15T10:00:00Z"),
                incident, new EventEnvelope.Actor(7L, "OPERATOR", "Ana"),
                Map.of("fromStatus", "REPORTED", "toStatus", "VALIDATED"));
    }
}
