package com.urbanpulse.backend.lifecycle.domain;

/**
 * Entrega por correo de una notificación (spec lifecycle/005, decisión 3). Una notificación a la que no se pidió
 * correo no tiene ninguna (null).
 */
public enum EmailStatus {
    PENDING,
    SENT,
    FAILED
}
