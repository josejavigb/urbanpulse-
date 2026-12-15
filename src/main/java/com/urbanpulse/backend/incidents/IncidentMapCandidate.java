package com.urbanpulse.backend.incidents;

import java.time.Instant;

/** Proyección pública de P2 para representar un punto sin cargar la entidad ni su detalle. */
public record IncidentMapCandidate(
        Long id, String title, IncidentStatus status, Long categoryId, IncidentPriority priority,
        double latitude, double longitude, Instant createdAt, String normalizedAddress) {
}
