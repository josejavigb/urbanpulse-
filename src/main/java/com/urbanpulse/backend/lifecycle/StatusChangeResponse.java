package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Una fila del historial de cambios de estado (spec lifecycle/001, contrato). actorId nulo significa "Sistema" (el
 * cierre automatico por plazo, spec 006).
 */
public record StatusChangeResponse(Long id, Long incidentId, Long actorId, String fromStatus, String toStatus,
                                   String reason, Instant createdAt) {
}
