package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/** Plazo de cierre automático de una categoría, en días (spec lifecycle/017). */
public record AutoCloseDeadlineResponse(Long categoryId, int days, Long updatedBy, Instant updatedAt) {
}
