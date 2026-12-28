package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

/** La prioridad sugerida de una categoría; quién y cuándo la fijó está en la auditoría (spec lifecycle/023). */
public record PrioritySuggestionResponse(Long categoryId, IncidentPriority priority) {
}
