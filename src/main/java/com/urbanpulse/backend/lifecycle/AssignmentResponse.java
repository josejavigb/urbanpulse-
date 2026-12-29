package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una asignación del historial, sin ids de personas ni de equipos (specs lifecycle/002 y 023). Los nombres designados
 * son nulos si la asignación es a todo el departamento; acceptedByName, hasta que un técnico acepta con :start, y
 * endedAt mientras la asignación está activa.
 */
public record AssignmentResponse(Long id, Long incidentId, Long departmentId, String designatedTechnicianName,
                                 String designatedTeamName, String acceptedByName, Instant startedAt,
                                 Instant endedAt) {
}
