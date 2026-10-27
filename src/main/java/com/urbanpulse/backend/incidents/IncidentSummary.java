package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Elemento del listado de incidencias (sin ubicacion ni descripcion).
 */
public record IncidentSummary(Long id, String title, IncidentStatus status, String category,
                              Instant createdAt, Instant updatedAt) {
}
