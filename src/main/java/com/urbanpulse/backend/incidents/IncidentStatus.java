package com.urbanpulse.backend.incidents;

import java.util.Arrays;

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
    CLOSED;

    /**
     * Indica si se puede pasar de este estado a {@code target}, segun la tabla de lifecycle/001
     * (spec incidents/002), mas IN_PROGRESS -> ASSIGNED al reasignar una incidencia en curso (spec lifecycle/018)
     * y ASSIGNED -> REJECTED (spec lifecycle/027), que lifecycle limita a las que nunca se han resuelto. Pasar al mismo
     * estado no esta permitido: "solicitar informacion" no cambia el estado y no pasa por aqui.
     */
    public boolean canTransitionTo(IncidentStatus target) {
        return switch (this) {
            case REPORTED -> target == VALIDATED || target == REJECTED;
            case VALIDATED -> target == REJECTED || target == ASSIGNED;
            case ASSIGNED -> target == IN_PROGRESS || target == REJECTED;
            case IN_PROGRESS -> target == RESOLVED || target == ASSIGNED;
            case RESOLVED -> target == CLOSED || target == REOPENED;
            case REOPENED -> target == ASSIGNED;
            case REJECTED, CLOSED -> false;
        };
    }

    /**
     * Estado final: no tiene transiciones de salida (REJECTED y CLOSED). Ya no admite adjuntos ni comentarios (specs incidents/005 y 006).
     */
    public boolean isFinal() {
        return Arrays.stream(values()).noneMatch(this::canTransitionTo);
    }
}
