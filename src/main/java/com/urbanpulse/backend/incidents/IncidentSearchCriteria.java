package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.Set;

/**
 * Filtros para las incidencias del personal. createdToExclusive no se incluye en el resultado.
 */
public record IncidentSearchCriteria(
        Set<IncidentStatus> statuses,
        Long categoryId,
        Instant createdFromInclusive,
        Instant createdToExclusive,
        IncidentPriority priority
) {
    public IncidentSearchCriteria {
        statuses = Set.copyOf(statuses);
        if (statuses.isEmpty()) {
            throw new IllegalArgumentException("La consulta debe incluir al menos un estado");
        }
        if (createdFromInclusive != null && createdToExclusive != null
                && !createdFromInclusive.isBefore(createdToExclusive)) {
            throw new IllegalArgumentException("createdFromInclusive debe ser anterior a createdToExclusive");
        }
    }
}
