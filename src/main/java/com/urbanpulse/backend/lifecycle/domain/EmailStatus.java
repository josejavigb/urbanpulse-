package com.urbanpulse.backend.lifecycle.domain;

/**
 * Entrega por correo de una notificación (spec lifecycle/005, decisión 3). Una notificación a la que no se pidió
 * correo no tiene ninguna (null). SENDING es la reserva confirmada antes de enviar (spec lifecycle/008, D-L12).
 */
public enum EmailStatus {
    PENDING,
    SENDING,
    SENT,
    FAILED
}
