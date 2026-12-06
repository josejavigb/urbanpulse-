package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.UUID;

/**
 * Elemento del listado de incidencias (sin ubicacion ni descripcion).
 */
public record IncidentSummary(Long id, UUID uuid, String title, IncidentStatus status, Long categoryId,
                              Instant createdAt, Instant updatedAt) {
}
