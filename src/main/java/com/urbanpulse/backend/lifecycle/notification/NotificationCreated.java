package com.urbanpulse.backend.lifecycle.notification;

/**
 * Evento interno de lifecycle (spec lifecycle/005): se ha guardado una notificación cuyo destinatario quiere también
 * el correo, con la entrega en PENDING (ADR-0004).
 */
public record NotificationCreated(Long notificationId) {
}
