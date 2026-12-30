package com.urbanpulse.backend.shared.delivery.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.urbanpulse.backend.shared.delivery.DeliveryReply;
import com.urbanpulse.backend.shared.delivery.DeliveryUnavailableException;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver.Reply;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * deliverAndRead contra un receptor simulado (spec shared/006). Sin contexto de Spring, con los registros de verdad de
 * Resilience4j y Micrometer, como los tests de deliver, que no cambian.
 */
@ExtendWith(OutputCaptureExtension.class)
class HttpServiceDeliveryClientReadTest {

    private static final String KEY = "clave-de-servicio-de-prueba";
    private static final String CONTEXT = "{\"district\":\"Centro\",\"radiusMeters\":150,\"assets\":[\"BUS_STOP 3948\"]}";

    /** Una respuesta de prueba, como la que definirá P5 en urbancontext/014. */
    record Context(String district, int radiusMeters, List<String> assets) {
    }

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

    @ParameterizedTest
    @CsvSource({"201, application/json", "200, application/json; charset=utf-8"})
    void deliverAndRead_withReadableJson_returnsTheBody(int status, String contentType) {
        // given
        receiver.replyAlways(Reply.body(status, contentType, CONTEXT));

        // when: criterio 1
        DeliveryReply<Context> reply = client(fast()).deliverAndRead("external-data", envelope(), Context.class);

        // then
        assertThat(reply).isEqualTo(new DeliveryReply<>(true, status,
                new Context("Centro", 150, List.of("BUS_STOP 3948"))));
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @Test
    void deliverAndRead_ignoresUnknownFields() {
        // given: el servicio añade un campo que el monolito todavía no conoce
        receiver.replyAlways(Reply.body(201, "application/json",
                "{\"district\":\"Este\",\"radiusMeters\":80,\"assets\":[],\"weather\":{\"rainMm\":2.5}}"));

        // when: criterio 2
        DeliveryReply<Context> reply = client(fast()).deliverAndRead("external-data", envelope(), Context.class);

        // then
        assertThat(reply.delivered()).isTrue();
        assertThat(reply.body()).isEqualTo(new Context("Este", 80, List.of()));
    }

    @Test
    void deliverAndRead_neverLogsTheBody(CapturedOutput output) {
        // given
        receiver.replyAlways(Reply.body(201, "application/json",
                "{\"district\":\"texto-que-no-sale-en-el-log\",\"radiusMeters\":1,\"assets\":[]}"));
        EventEnvelope envelope = envelope();

        // when: criterio 8
        client(fast()).deliverAndRead("external-data", envelope, Context.class);

        // then: el eventId y el tamaño, nunca el contenido ni la clave
        assertThat(output).contains(envelope.eventId().toString(), "bytes=", "codigo=201", "type=INCIDENT_CREATED")
                .doesNotContain("texto-que-no-sale-en-el-log").doesNotContain(KEY);
    }

    static Stream<Arguments> unreadableReplies() {
        return Stream.of(
                Arguments.of("vacía", Reply.body(200, "application/json", "")),
                Arguments.of("sin Content-Type", Reply.body(200, null, CONTEXT)),
                Arguments.of("Content-Type que no es JSON", Reply.body(200, "text/plain", CONTEXT)),
                Arguments.of("JSON mal formado", Reply.body(200, "application/json", "{\"district\":")),
                Arguments.of("un array donde va un objeto", Reply.body(200, "application/json", "[1,2]")),
                Arguments.of("un texto donde va un número",
                        Reply.body(200, "application/json", "{\"radiusMeters\":\"cien\"}")),
                Arguments.of("JSON null", Reply.body(200, "application/json", "null")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unreadableReplies")
    void deliverAndRead_withUnreadableBody_recordsAFailedEventWithoutRetrying(String name, Reply unreadable,
                                                                              CapturedOutput output) {
        // given
        receiver.replyAlways(unreadable);
        EventEnvelope envelope = envelope();

        // when: criterio 3
        DeliveryReply<Context> reply = client(fast()).deliverAndRead("external-data", envelope, Context.class);

        // then: rechazada con su 2xx, guardada una vez y sin reintentar
        assertThat(reply).isEqualTo(new DeliveryReply<Context>(false, 200, null));
        assertThat(receiver.received()).hasSize(1);
        verify(failedEvents).record("external-data", envelope, 200);
        assertThat(meters.counter("sli_failed_events", "destination", "external-data", "type", "INCIDENT_CREATED")
                .count()).isEqualTo(1.0);
        assertThat(output).contains("Respuesta ilegible", envelope.eventId().toString(), "codigo=200",
                "type=INCIDENT_CREATED").doesNotContain("\"district\":\"Centro\"").doesNotContain(KEY);
    }

    @Test
    void deliverAndRead_aboveMaxResponseBytes_recordsAFailedEvent_andAtTheLimitReadsIt() {
        // given: un máximo justo del tamaño de CONTEXT
        int limit = CONTEXT.length();
        HttpServiceDeliveryClient client = client(properties(Duration.ofSeconds(2), Duration.ofSeconds(15), limit));

        // when / then: criterio 3, en el límite se lee
        receiver.reply(Reply.body(201, "application/json", CONTEXT));
        assertThat(client.deliverAndRead("external-data", envelope(), Context.class).delivered()).isTrue();

        // and: con un byte más, es ilegible
        receiver.reply(Reply.body(201, "application/json", CONTEXT + " "));
        EventEnvelope envelope = envelope();
        assertThat(client.deliverAndRead("external-data", envelope, Context.class))
                .isEqualTo(new DeliveryReply<Context>(false, 201, null));
        verify(failedEvents).record("external-data", envelope, 201);
        assertThat(receiver.received()).hasSize(2);
        assertThat(meters.counter("sli_failed_events", "destination", "external-data", "type", "INCIDENT_CREATED")
                .count()).isEqualTo(1.0);
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 429, 500, 503})
    void deliverAndRead_retriesTransientFailures_thenThrows(int status) {
        // given
        receiver.replyAlways(Reply.status(status));

        // when / then: criterio 4
        assertThatThrownBy(() -> client(fast()).deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(receiver.received()).hasSize(3);
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @Test
    void deliverAndRead_afterADroppedConnection_readsTheNextReply() {
        // given
        receiver.reply(Reply.drop(), Reply.body(201, "application/json", CONTEXT));

        // when / then: criterio 4
        assertThat(client(fast()).deliverAndRead("external-data", envelope(), Context.class).delivered()).isTrue();
        assertThat(receiver.received()).hasSize(2);
    }

    @Test
    void deliverAndRead_withSlowBody_countsAgainstTheAttemptTimeout() {
        // given: llegan las cabeceras y el cuerpo no; 500 ms por intento y 2 s en total
        receiver.replyAlways(Reply.stalledBody(201, Duration.ofSeconds(5)));
        long start = System.nanoTime();

        // when / then: criterio 4, no se queda colgado esperando el cuerpo
        assertThatThrownBy(() -> client(properties(Duration.ofMillis(500), Duration.ofSeconds(2), 262_144))
                .deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2_500));
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void deliverAndRead_withAuthError_throwsAndCounts(int status) {
        // given
        receiver.replyAlways(Reply.status(status));

        // when / then: criterio 5
        assertThatThrownBy(() -> client(fast()).deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(receiver.received()).hasSize(1);
        assertThat(meters.counter("sli_outbox_auth_errors", "destination", "external-data").count()).isEqualTo(1.0);
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @Test
    void deliverAndRead_withoutConfiguredDestination_throws() {
        // given
        DeliveryProperties noUrl = new DeliveryProperties(
                Map.of("external-data", new DeliveryProperties.Destination("", KEY)), Duration.ofSeconds(2),
                Duration.ofSeconds(2), Duration.ofSeconds(15), new DeliveryProperties.Retry(3, Duration.ofMillis(50), 2,
                0.25), new DeliveryProperties.CircuitBreaker(10, 5, 50, Duration.ofSeconds(10), 2), 262_144);

        // when / then: criterio 5
        assertThatThrownBy(() -> client(noUrl).deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class)
                .hasMessageContaining("URBANPULSE_DELIVERY_EXTERNAL_DATA_URL");
        assertThat(receiver.received()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 409, 422})
    void deliverAndRead_withPermanentRejection_recordsAFailedEvent(int status) {
        // given
        receiver.replyAlways(Reply.status(status));
        EventEnvelope envelope = envelope();

        // when: criterio 6
        DeliveryReply<Context> reply = client(fast()).deliverAndRead("external-data", envelope, Context.class);

        // then
        assertThat(reply).isEqualTo(new DeliveryReply<Context>(false, status, null));
        assertThat(receiver.received()).hasSize(1);
        verify(failedEvents).record("external-data", envelope, status);
    }

    @Test
    @Tag("regression")
    void deliverAndRead_withASlowErrorBody_classifiesByTheStatusLikeDeliver() {
        // given: un 422 y un 401 cuyas cabeceras llegan a tiempo y el cuerpo no; 500 ms por intento
        HttpServiceDeliveryClient client = client(properties(Duration.ofMillis(500), Duration.ofSeconds(2), 262_144));
        EventEnvelope rejected = envelope();
        receiver.reply(Reply.stalledBody(422, Duration.ofSeconds(5)));

        // when / then: criterio 6, el 422 es un rechazo definitivo, no un tiempo agotado
        assertThat(client.deliverAndRead("external-data", rejected, Context.class))
                .isEqualTo(new DeliveryReply<Context>(false, 422, null));
        verify(failedEvents).record("external-data", rejected, 422);
        assertThat(receiver.received()).hasSize(1);

        // and: criterio 5, el 401 cuenta como error de clave y no se reintenta
        receiver.reply(Reply.stalledBody(401, Duration.ofSeconds(5)));
        assertThatThrownBy(() -> client.deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("clave");
        assertThat(receiver.received()).hasSize(2);
        assertThat(meters.counter("sli_outbox_auth_errors", "destination", "external-data").count()).isEqualTo(1.0);
    }

    @Test
    void deliverAndRead_andDeliver_shareTheCircuit() {
        // given: deliverAndRead abre el circuito del destino
        HttpServiceDeliveryClient client = client(fast());
        receiver.replyAlways(Reply.status(503));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.deliverAndRead("external-data", envelope(), Context.class))
                    .isInstanceOf(DeliveryUnavailableException.class);
        }
        int callsBefore = receiver.received().size();

        // when / then: criterio 9, deliver lo encuentra abierto y no llama al receptor
        assertThatThrownBy(() -> client.deliver("external-data", envelope()))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("circuito");
        assertThat(receiver.received()).hasSize(callsBefore);
    }

    @Test
    void deliverAndRead_findsTheCircuitOpenedByDeliver() {
        // given: deliver abre el circuito del destino
        HttpServiceDeliveryClient client = client(fast());
        receiver.replyAlways(Reply.status(503));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.deliver("external-data", envelope()))
                    .isInstanceOf(DeliveryUnavailableException.class);
        }
        int callsBefore = receiver.received().size();

        // when / then: criterios 5 y 9, deliverAndRead lo encuentra abierto y no llama al receptor
        assertThatThrownBy(() -> client.deliverAndRead("external-data", envelope(), Context.class))
                .isInstanceOf(DeliveryUnavailableException.class).hasMessageContaining("circuito");
        assertThat(receiver.received()).hasSize(callsBefore);
        verify(failedEvents, never()).record(any(), any(), anyInt());
    }

    @ParameterizedTest
    @CsvSource({"application/json, true", "application/json; charset=UTF-8, true", "APPLICATION/JSON, true",
            "application/problem+json, true", "text/json, false", "text/plain, false", "application/xml, false"})
    void isJson_acceptsJsonAndItsSuffixTypes(String contentType, boolean expected) {
        assertThat(HttpServiceDeliveryClient.isJson(contentType)).isEqualTo(expected);
    }

    private HttpServiceDeliveryClient client(DeliveryProperties properties) {
        return new HttpServiceDeliveryClient(properties, failedEvents, JsonMapper.builder().build(), meters,
                CircuitBreakerRegistry.ofDefaults(), RetryRegistry.ofDefaults());
    }

    private DeliveryProperties fast() {
        return properties(Duration.ofSeconds(2), Duration.ofSeconds(15), 262_144);
    }

    private DeliveryProperties properties(Duration readTimeout, Duration totalTimeout, int maxResponseBytes) {
        return new DeliveryProperties(Map.of("external-data", new DeliveryProperties.Destination(receiver.url(), KEY)),
                Duration.ofSeconds(2), readTimeout, totalTimeout,
                new DeliveryProperties.Retry(3, Duration.ofMillis(50), 2, 0.25),
                new DeliveryProperties.CircuitBreaker(10, 5, 50, Duration.ofSeconds(10), 2), maxResponseBytes);
    }

    private static EventEnvelope envelope() {
        return new EventEnvelope(UUID.randomUUID(), "INCIDENT_CREATED", 1, Instant.parse("2026-12-28T10:00:00Z"),
                UUID.randomUUID(), null, Map.of("latitude", 36.72, "longitude", -4.42));
    }
}
