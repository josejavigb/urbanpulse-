package com.urbanpulse.backend.shared.delivery.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.ServiceDeliveryClient;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver.Reply;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ensayo H-1 de punta a punta (DD-001; spec shared/004, criterios 2 y 11): un listener que entrega por el canal deja
 * la publicación pendiente si el receptor no responde, y el reenvío periódico la entrega después con el mismo
 * eventId; un receptor idempotente que guardó el evento y cortó la conexión acaba con una sola acción. Con tiempos
 * cortos: 1 s por intento, 3 s en total y el reenvío de las que llevan más de 4 s.
 */
@SpringBootTest(properties = {
        "urbanpulse.events.resubmit-enabled=true",
        "urbanpulse.events.resubmit-interval=500ms",
        "urbanpulse.events.resubmit-older-than=4s",
        "urbanpulse.delivery.read-timeout=1s",
        "urbanpulse.delivery.total-timeout=3s",
        "urbanpulse.delivery.retry.initial-wait=50ms",
        "urbanpulse.delivery.destinations.recovery-test.service-key=clave-de-prueba"})
@Import({TestcontainersConfiguration.class, DeliveryRecoveryIntegrationTest.DeliveringListener.class})
class DeliveryRecoveryIntegrationTest {

    private static final FakeReceiver RECEIVER = start();

    @DynamicPropertySource
    static void receiverUrl(DynamicPropertyRegistry registry) {
        registry.add("urbanpulse.delivery.destinations.recovery-test.url", RECEIVER::url);
    }

    @AfterAll
    static void stop() {
        RECEIVER.close();
    }

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void receiverWorksAndTheCircuitIsClosed() {
        RECEIVER.replyAlways(Reply.status(201));
        circuitBreakers.circuitBreaker("delivery-recovery-test").reset();
    }

    @Test
    void receiverDown_thePublicationStaysPendingAndIsDeliveredWithTheSameEventIdWhenItRecovers() {
        // given: el receptor está caído
        RECEIVER.replyAlways(Reply.status(503));
        RecoveryProbe probe = new RecoveryProbe(UUID.randomUUID());

        // when
        publish(probe);

        // then: falla tras sus intentos y la publicación queda pendiente
        await().atMost(Duration.ofSeconds(10)).until(() -> attemptsOf(probe) >= 3);
        assertThat(pending(probe)).isEqualTo(1);

        // and: al volver el receptor, el reenvío periódico lo entrega con el mismo eventId y la publicación se borra
        RECEIVER.replyAlways(Reply.status(201));
        await().atMost(Duration.ofSeconds(15)).until(() -> pending(probe) == 0);
        assertThat(RECEIVER.received().stream().filter(r -> r.body().contains(probe.eventId().toString())))
                .allSatisfy(r -> assertThat(r.body()).contains("\"eventId\":\"" + probe.eventId() + "\""));
    }

    @Test
    void receiverStoresAndDropsTheConnection_isResentWithTheSameEventIdAndEndsWithOneAction() {
        // given: el receptor guarda el evento y corta la conexión antes de responder, en los tres intentos
        RECEIVER.reply(Reply.drop(), Reply.drop(), Reply.drop());
        RecoveryProbe probe = new RecoveryProbe(UUID.randomUUID());

        // when
        publish(probe);

        // then: el reenvío vuelve a enviar el mismo eventId y, al responder, la publicación se borra
        await().atMost(Duration.ofSeconds(15)).until(() -> attemptsOf(probe) >= 4 && pending(probe) == 0);
        // un receptor idempotente descarta los repetidos por eventId: una sola acción
        assertThat(RECEIVER.received().stream().filter(r -> r.body().contains(probe.eventId().toString()))
                .map(r -> r.body()).distinct()).hasSize(1);
    }

    private void publish(RecoveryProbe probe) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(probe));
    }

    private long attemptsOf(RecoveryProbe probe) {
        return RECEIVER.received().stream().filter(r -> r.body().contains(probe.eventId().toString())).count();
    }

    private int pending(RecoveryProbe probe) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ?
                """, Integer.class, RecoveryProbe.class.getName(), probe.eventId().toString());
    }

    private static FakeReceiver start() {
        try {
            return new FakeReceiver();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Evento solo de este test. */
    record RecoveryProbe(UUID eventId) {
    }

    /** Listener de prueba que entrega cada evento al destino recovery-test, como hará el de cada dueño. */
    @TestConfiguration(proxyBeanMethods = false)
    static class DeliveringListener {

        private final ServiceDeliveryClient client;

        DeliveringListener(ServiceDeliveryClient client) {
            this.client = client;
        }

        @ApplicationModuleListener
        void on(RecoveryProbe probe) {
            client.deliver("recovery-test", new EventEnvelope(probe.eventId(), "RECOVERY_PROBE", 1,
                    Instant.parse("2026-12-15T10:00:00Z"), null, null, Map.of()));
        }
    }
}
