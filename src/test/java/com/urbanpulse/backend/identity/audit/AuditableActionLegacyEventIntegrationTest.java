package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.urbanpulse.backend.EventPublicationTestSupport;
import com.urbanpulse.backend.EventPublicationTestSupport.Publication;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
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
 * incidentUuid, fromStatus ni toStatus en el JSON, y antes de la spec lifecycle/030, sin relatedIncidentUuid. Sin @Transactional en la clase: la publicación se guarda de
 * verdad en event_publication, como en producción. Como las publicaciones se borran al completarse (spec shared/004),
 * se lee la del evento antes del commit y después se mete una copia pendiente en el formato antiguo.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditableActionLegacyEventIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private IncompleteEventPublications incompletePublications;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void resubmit_publicationWithoutTheNewFields_isStoredWithThemEmpty() throws Exception {
        // given: un evento con los campos nuevos, cuya publicación se lee antes del commit y que después se procesa
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 12L, "Validada",
                Instant.parse("2026-12-15T10:00:00Z")).withIncident(UUID.randomUUID())
                .withStatusChange("REPORTED", "VALIDATED");

        // when
        UUID legacyEventId = resubmitWithout(List.of("incidentUuid", "fromStatus", "toStatus", "relatedIncidentUuid"),
                event, legacy -> {
                    assertThat(legacy.incidentUuid()).isNull();
                    assertThat(legacy.fromStatus()).isNull();
                    assertThat(legacy.toStatus()).isNull();
                });

        // then: se guarda con las columnas nuevas vacías
        assertThat(jdbc.queryForMap("""
                SELECT action, resource_id, incident_uuid, from_status, to_status FROM audit_logs WHERE event_id = ?
                """, legacyEventId))
                .containsEntry("action", "INCIDENT_VALIDATED")
                .containsEntry("resource_id", 12L)
                .containsEntry("incident_uuid", null)
                .containsEntry("from_status", null)
                .containsEntry("to_status", null);
    }

    @Test
    void resubmit_mergeInThePreviousFormat_keepsItsDetailWithoutTheRelatedIncident() throws Exception {
        // given: spec lifecycle/030, criterio 3
        UUID survivor = UUID.randomUUID();
        String detail = "absorbedUuid=" + UUID.randomUUID();
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_MERGED", "INCIDENT", 12L, detail,
                Instant.parse("2026-12-30T10:00:00Z")).withIncident(survivor);

        // when
        UUID legacyEventId = resubmitWithout(List.of("relatedIncidentUuid"), event,
                legacy -> assertThat(legacy.relatedIncidentUuid()).isNull());

        // then
        assertThat(jdbc.queryForMap("""
                SELECT incident_uuid, detail, related_incident_uuid FROM audit_logs WHERE event_id = ?
                """, legacyEventId))
                .containsEntry("incident_uuid", survivor)
                .containsEntry("detail", detail)
                .containsEntry("related_incident_uuid", null);
    }

    /**
     * Publica el evento y reenvía una copia pendiente sin esos campos y con otro eventId, que devuelve.
     */
    private UUID resubmitWithout(List<String> fields, AuditableAction event, Consumer<AuditableAction> check)
            throws Exception {
        String eventId = event.eventId().toString();
        List<Publication> publications = new TransactionTemplate(transactionManager).execute(status -> {
            events.publishEvent(event);
            return EventPublicationTestSupport.capture(jdbc, AuditableAction.class, "eventId", eventId);
        });
        assertThat(publications).isNotEmpty();
        await().atMost(MAX_WAIT).until(() ->
                EventPublicationTestSupport.pending(jdbc, AuditableAction.class, "eventId", eventId) == 0);

        UUID legacyEventId = UUID.randomUUID();
        for (Publication publication : publications) {
            ObjectNode legacy = (ObjectNode) JSON.readTree(publication.serializedEvent());
            legacy.remove(fields);
            legacy.put("eventId", legacyEventId.toString());
            EventPublicationTestSupport.insertPending(jdbc, publication, JSON.writeValueAsString(legacy));
        }
        AtomicInteger resubmitted = new AtomicInteger();
        incompletePublications.resubmitIncompletePublications(publication -> {
            // Leer el evento falla aquí si los campos ausentes no se toleran
            boolean mine = publication.getEvent() instanceof AuditableAction legacy
                    && legacy.eventId().equals(legacyEventId);
            if (mine) {
                check.accept((AuditableAction) publication.getEvent());
                resubmitted.incrementAndGet();
            }
            return mine;
        });

        // La publicación se completa y se borra
        assertThat(resubmitted.get()).isEqualTo(publications.size());
        await().atMost(MAX_WAIT).until(() -> EventPublicationTestSupport.pending(jdbc, AuditableAction.class,
                "eventId", legacyEventId.toString()) == 0);
        return legacyEventId;
    }
}
