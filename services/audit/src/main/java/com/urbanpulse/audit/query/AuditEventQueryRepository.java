package com.urbanpulse.audit.query;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class AuditEventQueryRepository {

    // Un evento con incidencia es siempre de tipo INCIDENT: la respuesta y el filtro usan la misma regla
    private static final String RESOURCE_TYPE =
            "case when e.incident_uuid is not null then 'INCIDENT' else e.resource_type end";

    private static final String SELECT = """
            select e.event_id, e.type, e.occurred_at, e.incident_uuid, e.related_incident_uuid, %s as resource_type,
                case when e.incident_uuid is null then e.resource_id end as resource_id,
                e.actor_id, e.actor_role, e.actor_name, e.from_status, e.to_status, e.detail_hash, t.detail
            from audit_events e
            left join audit_event_texts t on t.event_id = e.event_id
            """.formatted(RESOURCE_TYPE);

    private final JdbcClient jdbc;

    AuditEventQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Del más reciente al más antiguo, desde el siguiente al cursor. Solo pone las condiciones que se piden. */
    List<AuditEventResponse> find(AuditEventQuery query, EventCursor cursor, int limit) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        if (query.incidentUuid() != null) {
            // Una unión o una separación está en la historia de las dos
            conditions.add("(e.incident_uuid = :incidentUuid or e.related_incident_uuid = :incidentUuid)");
            params.put("incidentUuid", query.incidentUuid());
        }
        if (query.resourceType() != null) {
            conditions.add(RESOURCE_TYPE + " = :resourceType");
            params.put("resourceType", query.resourceType());
        }
        if (query.actorId() != null) {
            conditions.add("e.actor_id = :actorId");
            params.put("actorId", query.actorId());
        }
        if (query.type() != null) {
            conditions.add("e.type = :type");
            params.put("type", query.type());
        }
        if (query.from() != null) {
            conditions.add("e.occurred_at >= :from");
            params.put("from", utc(query.from()));
        }
        if (query.to() != null) {
            conditions.add("e.occurred_at < :to");
            params.put("to", utc(query.to()));
        }
        if (cursor != null) {
            // Comparando la fila entera, un índice por (occurred_at, event_id) empieza a leer en el cursor
            conditions.add("(e.occurred_at, e.event_id) < (:cursorAt, :cursorId)");
            params.put("cursorAt", utc(cursor.occurredAt()));
            params.put("cursorId", cursor.eventId());
        }
        String where = conditions.isEmpty() ? "" : "where " + String.join(" and ", conditions);
        params.put("limit", limit);
        return jdbc.sql(SELECT + where + " order by e.occurred_at desc, e.event_id desc limit :limit")
                .params(params)
                .query((row, number) -> toResponse(row))
                .list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static AuditEventResponse toResponse(ResultSet row) throws SQLException {
        Long actorId = row.getObject("actor_id", Long.class);
        AuditEventResponse.Actor actor = actorId == null ? null
                : new AuditEventResponse.Actor(actorId, row.getString("actor_role"), row.getString("actor_name"));
        // Queda la huella pero no el texto: se borró
        String text = row.getString("detail");
        AuditEventResponse.Detail detail = row.getString("detail_hash") == null ? null
                : new AuditEventResponse.Detail(text, text == null);
        return new AuditEventResponse(row.getObject("event_id", UUID.class), row.getString("type"),
                row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                row.getObject("incident_uuid", UUID.class), row.getObject("related_incident_uuid", UUID.class),
                row.getString("resource_type"),
                row.getObject("resource_id", Long.class), actor,
                row.getString("from_status"), row.getString("to_status"), detail);
    }
}
