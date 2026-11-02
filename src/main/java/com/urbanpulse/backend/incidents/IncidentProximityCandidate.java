package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Representación simplificada de una incidencia para cálculos espaciales y duplicados (spec search/006).
 */
public record IncidentProximityCandidate(
        Long id,
        double latitude,
        double longitude,
        Instant createdAt,
        IncidentStatus status,
        Long categoryId
) {}

