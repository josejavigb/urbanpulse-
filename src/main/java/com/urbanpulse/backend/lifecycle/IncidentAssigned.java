package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una incidencia se ha asignado o reasignado a un departamento (spec lifecycle/010). Se publica dentro de la
 * transacción de :assign. occurredAt es el instante en que empieza la asignación nueva (startedAt de la
 * asignación), el mismo que el del StatusChange que se guarda, también al reasignar (ASSIGNED -> ASSIGNED);
 * al reasignar lo que no se publica es IncidentStatusChanged.
 */
public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt) {
}
