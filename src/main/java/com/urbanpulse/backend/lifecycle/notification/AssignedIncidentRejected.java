package com.urbanpulse.backend.lifecycle.notification;

import java.time.Instant;

/**
 * Se ha rechazado una incidencia que ya estaba asignada (spec lifecycle/027), con los datos de su asignación activa, para
 * avisar a quien la tenía. Evento interno de lifecycle, como AssignmentWithdrawn. Se publica en la transacción de :reject.
 */
public record AssignedIncidentRejected(Long incidentId, Long departmentId, Long designatedTechnicianId,
                                       Long designatedTeamId, Instant occurredAt) {
}
