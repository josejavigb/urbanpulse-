package com.urbanpulse.backend.lifecycle;

/**
 * Resultado de fijar un plazo (spec lifecycle/017, decisión 3): created es true si la categoría no tenía, para que el
 * controlador responda 201 con Location; si lo sustituye o ya era el mismo, 200.
 */
public record AutoCloseDeadlineSetResult(AutoCloseDeadlineResponse deadline, boolean created) {
}
