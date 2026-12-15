package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una incidencia se ha asignado o reasignado a un departamento (spec lifecycle/010). Se publica dentro de la
 * transacción de :assign. occurredAt es el instante en que empieza la asignación nueva (startedAt de la
 * asignación), el mismo que el del StatusChange que se guarda, también al reasignar (ASSIGNED -> ASSIGNED);
 * al reasignar lo que no se publica es IncidentStatusChanged. designatedTechnicianId y designatedTeamId: el técnico o
 * el equipo que eligió el operador, o nulos si la asignación es a todo el departamento (spec lifecycle/015). Nunca los
 * dos a la vez. Van en el evento para que el aviso salga solo de sus campos; search los ignora (spec 015, Q-3).
 */
public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt, Long designatedTechnicianId,
                               Long designatedTeamId) {
}
