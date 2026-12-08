package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.lifecycle.domain.ReasonLimits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de :set-priority (spec lifecycle/004): prioridad y motivo obligatorios, el motivo hasta 2000 caracteres como
 * el resto de motivos. Un valor de prioridad que no existe se rechaza con 400 MALFORMED_REQUEST. acceptedSuggestion
 * (spec lifecycle/012) es opcional: true si el operador acepta la prioridad sugerida para la categoría; sin él, false.
 */
public record SetPriorityRequest(
        @NotNull IncidentPriority priority,
        @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason,
        Boolean acceptedSuggestion) {
}
