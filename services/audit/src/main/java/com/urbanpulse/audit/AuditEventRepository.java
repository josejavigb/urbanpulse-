package com.urbanpulse.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AuditEventRepository {

    private static final String INSERT_EVENT = """
            insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid,
                resource_type, resource_id, actor_id, actor_role, actor_name, from_status, to_status,
                detail_hash, payload)
            values (:eventId, :type, :version, :occurredAt, :receivedAt, :incidentUuid,
                :resourceType, :resourceId, :actorId, :actorRole, :actorName, :fromStatus, :toStatus,
                :detailHash, cast(:payload as jsonb))
            on conflict (event_id) do nothing
            returning id
            """;

    private static final String INSERT_TEXT =
            "insert into audit_event_texts (event_id, detail, salt) values (:eventId, :detail, :salt)";

    private final JdbcClient jdbc;

    AuditEventRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** false si ya había un evento con ese eventId. */
    boolean insertEvent(AuditEventEnvelope envelope, String detailHash, String payload, String actorName) {
        Map<String, Object> data = envelope.data();
        AuditEventEnvelope.Actor actor = envelope.actor();

        return jdbc.sql(INSERT_EVENT)
                .param("eventId", envelope.eventId())
                .param("type", envelope.type())
                .param("version", envelope.version())
                .param("occurredAt", Timestamp.from(envelope.occurredAt()))
                .param("receivedAt", Timestamp.from(Instant.now()))
                .param("incidentUuid", envelope.incidentUuid())
                .param("resourceType", data.get("resourceType"))
                .param("resourceId", data.get("resourceId"))
                .param("actorId", actor == null ? null : actor.id())
                .param("actorRole", actor == null ? null : actor.role())
                .param("actorName", actorName)
                .param("fromStatus", data.get("fromStatus"))
                .param("toStatus", data.get("toStatus"))
                .param("detailHash", detailHash)
                .param("payload", payload)
                .query(Long.class)
                .optional()
                .isPresent();
    }

    void insertText(UUID eventId, String detail, byte[] salt) {
        jdbc.sql(INSERT_TEXT)
                .param("eventId", eventId)
                .param("detail", detail)
                .param("salt", salt)
                .update();
    }
}
