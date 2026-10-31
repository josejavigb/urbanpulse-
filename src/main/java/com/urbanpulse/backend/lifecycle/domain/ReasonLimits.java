package com.urbanpulse.backend.lifecycle.domain;

/**
 * Límite de longitud de los motivos del ciclo de vida, compartido por las peticiones de la API y las columnas reason
 * de status_changes y priority_changes.
 */
public final class ReasonLimits {

    /** Máximo de caracteres de un motivo, igual que un comentario de incidents (spec lifecycle/001). */
    public static final int MAX_REASON_LENGTH = 2000;

    private ReasonLimits() {
    }
}
