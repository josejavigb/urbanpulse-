package com.urbanpulse.audit.query;

import com.urbanpulse.audit.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Dónde acabó una página: fecha y eventId, sin el id de la fila, que es un dato interno. */
record EventCursor(Instant occurredAt, UUID eventId) {

    String encode() {
        String text = occurredAt + "|" + eventId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    static EventCursor decode(String token) {
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8).split("\\|");
            if (parts.length == 2) {
                Instant occurredAt = Instant.parse(parts[0]);
                if (AuditEventQuery.inRange(occurredAt)) {
                    return new EventCursor(occurredAt, UUID.fromString(parts[1]));
                }
            }
        } catch (IllegalArgumentException | DateTimeParseException e) {
            // se informa abajo
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE_TOKEN", "El pageToken no es válido");
    }
}
