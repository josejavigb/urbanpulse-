package com.urbanpulse.backend.shared.delivery;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sobre común de los eventos que el monolito entrega a otro servicio (ADR-0023, spec shared/004). Los nombres de los
 * campos son los del JSON.
 *
 * @param eventId      identifica el evento: el receptor descarta los repetidos por él
 * @param type         qué ha pasado, en MAYUSCULAS_SNAKE (INCIDENT_VALIDATED); el receptor ignora los que no conoce
 * @param version      sube con un cambio incompatible en data
 * @param occurredAt   cuándo pasó
 * @param incidentUuid la incidencia (ADR-0018), o null si no es sobre una; el Long nunca sale del monolito
 * @param actor        quién lo hizo, o null en una acción del sistema
 * @param data         lo que define el DD de cada receptor
 */
public record EventEnvelope(UUID eventId, String type, int version, Instant occurredAt, UUID incidentUuid,
                            Actor actor, Map<String, Object> data) {

    public EventEnvelope {
        if (eventId == null || type == null || type.isBlank() || occurredAt == null) {
            throw new IllegalArgumentException("eventId, type y occurredAt son obligatorios");
        }
        if (version < 1) {
            throw new IllegalArgumentException("version empieza en 1");
        }
        // Copia que admite valores null: los datos de un receptor tienen campos opcionales (Map.copyOf no los admite)
        data = data == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    /**
     * Quién hizo la acción. name solo va con el personal (DD-003).
     */
    public record Actor(Long id, String role, String name) {
    }
}
