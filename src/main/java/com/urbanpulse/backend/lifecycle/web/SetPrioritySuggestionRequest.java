package com.urbanpulse.backend.lifecycle.web;

import com.urbanpulse.backend.incidents.IncidentPriority;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo de PUT /priority-suggestions/{categoryId} (spec lifecycle/012): la prioridad sugerida, obligatoria. Un valor
 * que no existe se rechaza con 400 MALFORMED_REQUEST.
 */
public record SetPrioritySuggestionRequest(@NotNull IncidentPriority priority) {
}
