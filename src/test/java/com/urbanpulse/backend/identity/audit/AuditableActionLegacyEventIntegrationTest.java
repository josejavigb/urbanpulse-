package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compatibilidad con publicaciones de AuditableAction guardadas antes de la spec shared/005 (criterio 7): sin
 * incidentUuid, fromStatus ni toStatus en el JSON. Sin @Transactional en la clase: la publicación se guarda de
 * verdad en event_publication, como en producción.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditableActionLegacyEventIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String TYPE = AuditableAction.class.getName();

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private IncompleteEventPublications incompletePublications;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void resubmit_publicationWithoutTheNewFields_isStoredWithThemEmpty() {
        // given: un evento con los campos nuevos, ya procesado
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 12L, "Validada",
                Instant.parse("2026-12-15T10:00:00Z")).withIncident(UUID.randomUUID())
                .withStatusChange("REPORTED", "VALIDATED");
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));
        await().atMost(MAX_WAIT).until(() -> pending(event.eventId()) == 0 && published(event.eventId()) > 0);

        // when: su publicación pasa al formato de antes (sin los tres campos) con otro eventId, y se reenvía
        UUID legacyEventId = UUID.randomUUID();
        jdbc.update("""
                UPDATE event_publication
                SET serialized_event = ((serialized_event::jsonb - 'incidentUuid' - 'fromStatus' - 'toStatus')
                                        || jsonb_build_object('eventId', ?::text))::text,
                    completion_date = NULL, status = NULL
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ?
                """, legacyEventId.toString(), TYPE, event.eventId().toString());
        AtomicInteger resubmitted = new AtomicInteger();
        incompletePublications.resubmitIncompletePublications(publication -> {
            // Leer el evento falla aquí si los campos ausentes no se toleran
            boolean mine = publication.getEvent() instanceof AuditableAction legacy
                    && legacy.eventId().equals(legacyEventId);
            if (mine) {
                AuditableAction legacy = (AuditableAction) publication.getEvent();
                assertThat(legacy.incidentUuid()).isNull();
                assertThat(legacy.fromStatus()).isNull();
                assertThat(legacy.toStatus()).isNull();
                resubmitted.incrementAndGet();
            }
            return mine;
        });

        // then: se guarda con las columnas nuevas vacías y la publicación queda completada
        assertThat(resubmitted.get()).isPositive();
        await().atMost(MAX_WAIT).until(() -> pending(legacyEventId) == 0);
        assertThat(jdbc.queryForMap("""
                SELECT action, resource_id, incident_uuid, from_status, to_status FROM audit_logs WHERE event_id = ?
                """, legacyEventId))
                .containsEntry("action", "INCIDENT_VALIDATED")
                .containsEntry("resource_id", 12L)
                .containsEntry("incident_uuid", null)
                .containsEntry("from_status", null)
                .containsEntry("to_status", null);
    }

    private int published(UUID eventId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ?
                """, Integer.class, TYPE, eventId.toString());
    }

    private int pending(UUID eventId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ? AND completion_date IS NULL
                """, Integer.class, TYPE, eventId.toString());
    }
}
