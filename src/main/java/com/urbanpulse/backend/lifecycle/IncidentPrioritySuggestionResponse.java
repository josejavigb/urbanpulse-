package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

/**
 * La prioridad sugerida para una incidencia por su categoría (spec lifecycle/012, criterios 8 y 9). categoryId es nulo
 * si la incidencia no tiene categoría; suggestedPriority, si no tiene categoría o la categoría no tiene sugerencia.
 */
public record IncidentPrioritySuggestionResponse(Long incidentId, Long categoryId,
                                                 IncidentPriority suggestedPriority) {
}
