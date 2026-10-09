package com.urbanpulse.backend.model;

/**
 * Ciclo de vida de una incidencia (ver seccion 4 del documento del proyecto).
 */
public enum IncidentStatus {
    REPORTED,
    VALIDATED,
    REJECTED,
    ASSIGNED,
    IN_PROGRESS,
    RESOLVED,
    REOPENED,
    CLOSED
}
