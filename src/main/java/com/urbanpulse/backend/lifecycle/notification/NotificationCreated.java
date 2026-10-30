package com.urbanpulse.backend.lifecycle.notification;

/**
 * Evento interno de lifecycle (spec lifecycle/005): se ha guardado una notificacion cuyo destinatario quiere tambien el
 * correo, con la entrega en PENDING. Lo consume EmailNotificationListener despues del commit. Es publico porque lo
 * guarda y lo lee el registro de eventos (ADR-0004), pero el paquete es interno del modulo.
 */
public record NotificationCreated(Long notificationId) {
}
