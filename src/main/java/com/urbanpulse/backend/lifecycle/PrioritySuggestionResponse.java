package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

import java.time.Instant;

/** La prioridad sugerida de una categoría, con quién y cuándo la fijó (spec lifecycle/012). */
public record PrioritySuggestionResponse(Long categoryId, IncidentPriority priority, Long updatedBy,
                                         Instant updatedAt) {
}
