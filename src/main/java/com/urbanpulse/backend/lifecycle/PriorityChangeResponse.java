package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

import java.time.Instant;

/**
 * Un cambio del historial de prioridad (spec lifecycle/004, criterio 7). oldPriority es nulo si la incidencia no tenía
 * prioridad. actor depende de quién mira (spec lifecycle/023). assisted es true si se fijó aceptando la sugerida para su
 * categoría (spec lifecycle/012, criterio 17).
 */
public record PriorityChangeResponse(Long id, Long incidentId, ActorResponse actor, IncidentPriority oldPriority,
                                     IncidentPriority newPriority, String reason, boolean assisted,
                                     Instant createdAt) {
}
