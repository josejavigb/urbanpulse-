package com.urbanpulse.backend.lifecycle;

/** Preferencia de correo del usuario actual (spec lifecycle/005, contrato). */
public record NotificationPreferenceResponse(boolean emailEnabled) {
}
