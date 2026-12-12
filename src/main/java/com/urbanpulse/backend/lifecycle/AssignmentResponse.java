package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una asignación del historial (spec lifecycle/002, criterio 15). technicianId es nulo hasta que un técnico acepta
 * con :start, y endedAt mientras la asignación está activa. designatedTechnicianId y designatedTeamId: el técnico o el
 * equipo que eligió el operador al asignar, o nulos si la asignación es a todo el departamento (spec lifecycle/015).
 */
public record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                                 Instant startedAt, Instant endedAt, Long designatedTechnicianId,
                                 Long designatedTeamId) {
}
