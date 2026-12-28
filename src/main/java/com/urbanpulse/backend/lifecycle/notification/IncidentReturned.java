package com.urbanpulse.backend.lifecycle.notification;

import java.time.Instant;

/**
 * El técnico ha devuelto la incidencia a su departamento (spec lifecycle/027), para avisar a quien la asignó. Evento
 * interno de lifecycle, como AssignmentWithdrawn: IncidentAssigned avisaría a todo el departamento. Se publica en la
 * transacción de :return.
 */
public record IncidentReturned(Long incidentId, Long assignedBy, Instant occurredAt) {
}
