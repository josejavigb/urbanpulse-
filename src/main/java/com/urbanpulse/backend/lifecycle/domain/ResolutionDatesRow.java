package com.urbanpulse.backend.lifecycle.domain;

import java.time.Instant;

/**
 * Fila de StatusChangeRepository.findResolutionDatesAfter (spec 013): por incidencia, la fecha de su primer RESOLVED,
 * la de su cierre y el departamento de su asignación activa, o null si no los tiene.
 */
public record ResolutionDatesRow(Long incidentId, Instant firstResolvedAt, Instant closedAt, Long departmentId) {
}
