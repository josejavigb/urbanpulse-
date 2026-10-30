package com.urbanpulse.backend.incidents;

/**
 * Resultado de IncidentService.changePriority: la prioridad anterior (null si no tenia) y la incidencia ya cambiada,
 * como IncidentStatusTransition para el estado (spec lifecycle/004, decision 7).
 */
public record IncidentPriorityChange(IncidentPriority oldPriority, IncidentResponse incident) {
}
