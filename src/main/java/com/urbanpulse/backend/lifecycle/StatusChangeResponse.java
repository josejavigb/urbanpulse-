package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;

import java.time.Instant;

/**
 * Una fila del historial de cambios de estado (specs lifecycle/001 y 023). actor y reason dependen de quién mira:
 * reason llega nulo si no puede verlo.
 */
public record StatusChangeResponse(Long id, Long incidentId, ActorResponse actor, IncidentStatus fromStatus,
                                   IncidentStatus toStatus, String reason, Instant createdAt) {
}
