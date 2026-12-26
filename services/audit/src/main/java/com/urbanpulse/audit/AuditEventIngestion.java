package com.urbanpulse.audit;

import com.urbanpulse.audit.summary.AuditSummaries;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Guarda con JDBC los eventos de auditoría que llegan. La unicidad de event_id la decide la base de datos. */
@Service
public class AuditEventIngestion {

    private final AuditEventRepository repository;
    private final AuditSummaries summaries;
    private final JsonMapper jsonMapper;
    private final SecureRandom random = new SecureRandom();

    AuditEventIngestion(AuditEventRepository repository, AuditSummaries summaries, JsonMapper jsonMapper) {
        this.repository = repository;
        this.summaries = summaries;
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

        Map<String, Object> payload = new HashMap<>(envelope.data());
        payload.remove("detail");

        boolean created = repository.insertEvent(
                envelope, detailHash, jsonMapper.writeValueAsString(payload), actorNameToStore(envelope.actor()));
        // Si es repetido no se toca nada: el primero queda intacto y no se vuelve a contar
        if (!created) {
            return false;
        }
        if (detail != null) {
            repository.insertText(envelope.eventId(), detail, salt);
        }
        summaries.add(envelope.eventId());
        return true;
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
