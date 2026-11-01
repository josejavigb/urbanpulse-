package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.domain.ReasonLimits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Motivo de una acción del ciclo de vida (spec lifecycle/001). En :resolve es la nota de resolución.
 */
public record StatusChangeRequest(@NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {
}
