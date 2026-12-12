package com.urbanpulse.backend.lifecycle.notification;

import java.time.Instant;

/**
 * Al técnico que había empezado la incidencia se le ha retirado al reasignarla desde IN_PROGRESS (spec lifecycle/018,
 * decisión 7). Evento interno de lifecycle: va en este subpaquete para que no forme parte de su API pública, y
 * IncidentAssigned no cambia. Se publica en la transacción de :assign, después de IncidentAssigned y solo si el técnico
 * no es el designado de la asignación nueva. occurredAt es el inicio de la asignación nueva, el mismo que el de
 * IncidentAssigned.
 */
public record AssignmentWithdrawn(Long incidentId, Long technicianId, Instant occurredAt) {
}
