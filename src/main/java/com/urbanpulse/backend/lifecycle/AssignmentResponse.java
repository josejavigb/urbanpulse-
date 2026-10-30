package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una asignacion del historial (spec lifecycle/002, criterio 15). technicianId es nulo hasta que un tecnico acepta
 * con :start, y endedAt mientras la asignacion esta activa.
 */
public record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                                 Instant startedAt, Instant endedAt) {
}
