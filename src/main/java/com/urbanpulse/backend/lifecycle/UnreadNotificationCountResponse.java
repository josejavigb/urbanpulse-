package com.urbanpulse.backend.lifecycle;

/** Cuántos avisos del usuario actual no están leídos (spec lifecycle/009, contrato). */
public record UnreadNotificationCountResponse(long unreadCount) {
}
