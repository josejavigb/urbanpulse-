package com.urbanpulse.backend.lifecycle.domain;

/**
 * Entrega por correo de una notificacion (spec lifecycle/005, decision 3). Una notificacion sin correo pedido no tiene
 * ninguno (null).
 */
public enum EmailStatus {
    PENDING,
    SENT,
    FAILED
}
