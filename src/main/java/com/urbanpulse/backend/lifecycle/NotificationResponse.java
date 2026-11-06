package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/** Aviso dentro de la app que se devuelve a su destinatario (spec lifecycle/003, contrato). */
public record NotificationResponse(Long id, Long incidentId, String message, boolean read, Instant createdAt) {
}
