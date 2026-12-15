package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentPriority;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): la prioridad de una incidencia ha cambiado (spec lifecycle/011). Se publica dentro de
 * la transacción del cambio y solo si la prioridad cambia. oldPriority es nula si la incidencia no tenía prioridad.
 */
public record IncidentPriorityChanged(Long incidentId, IncidentPriority oldPriority, IncidentPriority newPriority,
                                      Long actorId, Instant occurredAt) {
}
