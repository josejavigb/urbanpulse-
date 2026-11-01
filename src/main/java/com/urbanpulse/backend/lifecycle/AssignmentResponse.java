package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una asignación del historial (spec lifecycle/002, criterio 15). technicianId es nulo hasta que un técnico acepta
 * con :start, y endedAt mientras la asignación está activa.
 */
public record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                                 Instant startedAt, Instant endedAt) {
}
