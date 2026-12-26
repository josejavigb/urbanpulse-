package com.urbanpulse.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Guarda con JDBC los eventos de auditoría que llegan. La unicidad de event_id la decide la base de datos. */
@Service
public class AuditEventIngestion {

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
    private final JsonMapper jsonMapper;
    private final SecureRandom random = new SecureRandom();

    AuditEventIngestion(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Guarda el evento si no existe ya. El texto libre va aparte, en su tabla: en el registro solo queda su huella.
     *
     * @return {@code true} si el evento es nuevo y se guarda ahora;
     *         {@code false} si su {@code eventId} ya estaba guardado
     */
    @Transactional
    public boolean ingest(AuditEventEnvelope envelope) {
        String detail = (String) envelope.data().get("detail"); // que es texto ya lo ha validado el sobre
        byte[] salt = detail == null ? null : newSalt();
        String detailHash = detail == null ? null : sha256Hex(salt, detail);

        boolean created = insertEvent(envelope, detailHash);
        // Si es repetido no se toca nada: el primero queda intacto
        if (created && detail != null) {
            insertText(envelope.eventId(), detail, salt);
        }
        return created;
    }

    /** false si ya había un evento con ese eventId. */
    private boolean insertEvent(AuditEventEnvelope envelope, String detailHash) {
        Map<String, Object> data = envelope.data();
        Map<String, Object> payload = new HashMap<>(data);
        payload.remove("detail");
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
                .param("actorName", actorNameToStore(actor))
                .param("fromStatus", data.get("fromStatus"))
                .param("toStatus", data.get("toStatus"))
                .param("detailHash", detailHash)
                .param("payload", jsonMapper.writeValueAsString(payload))
                .query(Long.class)
                .optional()
                .isPresent();
    }

    private void insertText(UUID eventId, String detail, byte[] salt) {
        jdbc.sql(INSERT_TEXT)
                .param("eventId", eventId)
                .param("detail", detail)
                .param("salt", salt)
                .update();
    }

    private byte[] newSalt() {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return salt;
    }

    private static String sha256Hex(byte[] salt, String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt);
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Del ciudadano solo se guarda el id (RQ-6 del DD-003): su nombre se descarta y el evento se acepta igual. */
    private static String actorNameToStore(AuditEventEnvelope.Actor actor) {
        if (actor == null || "CITIZEN".equals(actor.role())) {
            return null;
        }
        return actor.name();
    }
}
