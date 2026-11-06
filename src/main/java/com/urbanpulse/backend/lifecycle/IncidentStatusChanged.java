package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): una incidencia ha cambiado de estado (spec lifecycle/001). Se publica dentro de la
 * transacción del cambio, solo en las transiciones reales: "solicitar información" no lo publica. actorId es nulo
 * cuando el cambio lo hace el sistema (el cierre automático por plazo, spec 006).
 */
public record IncidentStatusChanged(Long incidentId, IncidentStatus fromStatus, IncidentStatus toStatus,
                                    Long actorId, Instant occurredAt) {
}
