package com.urbanpulse.backend.incidents;

/**
 * Resultado de un cambio de estado: el estado anterior y la incidencia ya actualizada.
 */
public record IncidentStatusTransition(IncidentStatus fromStatus, IncidentResponse incident) {
}
