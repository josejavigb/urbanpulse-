package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.Objects;

/**
 * Posición de lectura para la consulta de personal: prioridad, creación e ID en el orden de IncidentSearchCriteria.
 */
public record IncidentSearchCursor(IncidentPriority priority, Instant createdAt, Long id) {

    public IncidentSearchCursor {
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(id, "id");
    }

    public int priorityRank() {
        if (priority == null) {
            return 4;
        }
        return switch (priority) {
            case URGENT -> 0;
            case HIGH -> 1;
            case MEDIUM -> 2;
            case LOW -> 3;
        };
    }
}
