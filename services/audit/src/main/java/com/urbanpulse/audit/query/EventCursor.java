package com.urbanpulse.audit.query;

import java.time.Instant;
import java.util.UUID;

/** Dónde acabó una página: fecha y eventId, sin el id de la fila, que es un dato interno. */
record EventCursor(Instant occurredAt, UUID eventId) {

    String encode() {
        return PageToken.encode(occurredAt + "|" + eventId);
    }

    static EventCursor decode(String token) {
        return PageToken.decode(token, EventCursor::parse);
    }

    private static EventCursor parse(String content) {
        String[] parts = content.split("\\|");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Faltan datos");
        }
        Instant occurredAt = Instant.parse(parts[0]);
        if (!AuditEventQuery.inRange(occurredAt)) {
            throw new IllegalArgumentException("Fecha fuera de rango");
        }
        return new EventCursor(occurredAt, UUID.fromString(parts[1]));
    }
}
