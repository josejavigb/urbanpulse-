package com.urbanpulse.backend.shared.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reenvío periódico del registro de eventos (spec shared/004, criterios 1 a 3): una publicación cuyo listener falló se
 * vuelve a entregar sola, sin reiniciar, con el mismo evento, y al completarse se borra. Con tiempos cortos para el
 * test; los de producción son 15 s y 30 s.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, IncompletePublicationResubmitterIntegrationTest.ProbeListener.class})
@TestPropertySource(properties = {
        "urbanpulse.events.resubmit-enabled=true",
        "urbanpulse.events.resubmit-interval=500ms",
        "urbanpulse.events.resubmit-older-than=2s"})
class IncompletePublicationResubmitterIntegrationTest {

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ProbeListener listener;

    @Test
    void failedListener_isRetriedByTheSchedulerWithTheSameEventAndThePublicationIsDeleted() {
        // given: un evento cuyo listener falla la primera vez
        ResubmitProbe probe = new ResubmitProbe(UUID.randomUUID());
        listener.failTimes(probe.id(), 1);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(probe));

        // then: el primer intento falla y la publicación queda pendiente; antes del umbral no se reenvía
        await().atMost(Duration.ofSeconds(5)).until(() -> listener.attempts(probe.id()) == 1);
        assertThat(publications(probe)).isEqualTo(1);
        assertThat(listener.attempts(probe.id())).isEqualTo(1);

        // and: pasado el umbral, el planificador lo reenvía, el listener lo recibe igual y la publicación se borra
        await().atMost(Duration.ofSeconds(10)).until(() -> listener.delivered().contains(probe));
        assertThat(listener.attempts(probe.id())).isEqualTo(2);
        await().atMost(Duration.ofSeconds(5)).until(() -> publications(probe) == 0);
    }

    @Test
    void resubmittedPublication_isNotResubmittedAgainUntilTheThresholdPassesSinceTheLastResubmission() {
        // given: un evento cuyo listener falla siempre
        ResubmitProbe probe = new ResubmitProbe(UUID.randomUUID());
        listener.failTimes(probe.id(), Integer.MAX_VALUE);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(probe));
        await().atMost(Duration.ofSeconds(10)).until(() -> listener.attempts(probe.id()) >= 2);
        long secondAttempt = System.nanoTime();

        // then: con pasadas cada 500 ms, el siguiente reenvío espera otra vez el umbral (2 s) desde el anterior
        await().atMost(Duration.ofSeconds(10)).until(() -> listener.attempts(probe.id()) >= 3);
        assertThat(Duration.ofNanos(System.nanoTime() - secondAttempt)).isGreaterThan(Duration.ofMillis(1_500));
        listener.failTimes(probe.id(), 0);
    }

    private int publications(ResubmitProbe probe) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'id' = ?
                """, Integer.class, ResubmitProbe.class.getName(), probe.id().toString());
    }

    /** Evento solo de este test. */
    record ResubmitProbe(UUID id) {
    }

    /** Listener de prueba: falla las veces que se le diga y apunta cada intento. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeListener {

        private final Map<UUID, Integer> failuresLeft = new ConcurrentHashMap<>();
        private final Map<UUID, Integer> attempts = new ConcurrentHashMap<>();
        private final List<ResubmitProbe> delivered = new CopyOnWriteArrayList<>();

        @ApplicationModuleListener
        void on(ResubmitProbe probe) {
            attempts.merge(probe.id(), 1, Integer::sum);
            if (failuresLeft.getOrDefault(probe.id(), 0) > 0) {
                failuresLeft.merge(probe.id(), -1, Integer::sum);
                throw new IllegalStateException("fallo de prueba");
            }
            delivered.add(probe);
        }

        void failTimes(UUID id, int times) {
            failuresLeft.put(id, times);
        }

        int attempts(UUID id) {
            return attempts.getOrDefault(id, 0);
        }

        List<ResubmitProbe> delivered() {
            return delivered;
        }
    }
}
