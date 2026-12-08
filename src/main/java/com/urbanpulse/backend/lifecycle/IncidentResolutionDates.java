package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Fechas de una incidencia para el relleno del panel de operación (spec 013): su primer RESOLVED, su cierre (CLOSED,
 * a mano o por plazo) y el departamento de su asignación activa. Cada uno es null si la incidencia no lo tiene.
 * Fechas en UTC, con la precisión de status_changes.created_at.
 */
public record IncidentResolutionDates(Long incidentId, Instant firstResolvedAt, Instant closedAt, Long departmentId) {
}
