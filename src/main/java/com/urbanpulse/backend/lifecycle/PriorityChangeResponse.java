package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

import java.time.Instant;

/**
 * Un cambio del historial de prioridad (spec lifecycle/004, criterio 7). oldPriority es nulo si la incidencia no tenía
 * prioridad.
 */
public record PriorityChangeResponse(Long id, Long incidentId, Long actorId, IncidentPriority oldPriority,
                                     IncidentPriority newPriority, String reason, Instant createdAt) {
}
