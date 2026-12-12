package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.lifecycle.domain.ReasonLimits;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de :assign (spec lifecycle/002, decisión 2): departamento y motivo obligatorios, el motivo hasta 2000
 * caracteres como el resto de motivos. technicianId y teamId son opcionales y nunca van juntos (spec lifecycle/015):
 * el técnico o el equipo del departamento a quien se encarga.
 */
public record AssignRequest(
        @NotNull Long departmentId,
        @Schema(description = "Técnico del departamento a quien se encarga. Opcional; no se puede enviar con teamId")
        Long technicianId,
        @Schema(description = "Equipo del departamento a quien se encarga. Opcional; no se puede enviar con technicianId")
        Long teamId,
        @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {

    // Técnico o equipo, nunca los dos: con los dos, 422 VALIDATION_ERROR
    @AssertTrue(message = "Elige un técnico o un equipo, no los dos")
    boolean isTechnicianOrTeam() {
        return technicianId == null || teamId == null;
    }
}
