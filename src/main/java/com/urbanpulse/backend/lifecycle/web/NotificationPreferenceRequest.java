package com.urbanpulse.backend.lifecycle.web;

import jakarta.validation.constraints.NotNull;

/** Cuerpo de PUT /api/v1/notification-preferences (spec lifecycle/005, contrato): emailEnabled es obligatorio. */
public record NotificationPreferenceRequest(@NotNull Boolean emailEnabled) {
}
