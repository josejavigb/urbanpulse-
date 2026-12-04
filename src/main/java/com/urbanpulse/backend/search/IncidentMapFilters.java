package com.urbanpulse.backend.search;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/** Límites decimales para validar exactamente la extensión antes de convertir a coordenadas. */
public record IncidentMapFilters(
        BigDecimal minLatitude, BigDecimal maxLatitude, BigDecimal minLongitude, BigDecimal maxLongitude,
        Set<IncidentStatus> statuses, Long categoryId, IncidentPriority priority,
        LocalDate createdFrom, LocalDate createdTo) {
    public IncidentMapFilters {
        if (statuses != null) statuses = Set.copyOf(statuses);
    }
}
