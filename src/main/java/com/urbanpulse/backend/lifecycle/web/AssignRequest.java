package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.domain.ReasonLimits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de :assign (spec lifecycle/002, decisión 2): departamento y motivo obligatorios, el motivo hasta 2000
 * caracteres como el resto de motivos.
 */
public record AssignRequest(
        @NotNull Long departmentId,
        @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {
}
