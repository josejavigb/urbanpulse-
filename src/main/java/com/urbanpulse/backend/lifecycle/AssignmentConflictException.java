package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Dos asignaciones activas a la vez para la misma incidencia: 409 ASSIGNMENT_CONFLICT (spec lifecycle/002).
 */
public class AssignmentConflictException extends DomainException {

    public AssignmentConflictException(Long incidentId) {
        super(HttpStatus.CONFLICT, "ASSIGNMENT_CONFLICT",
                "La incidencia " + incidentId + " se ha asignado a la vez desde otra petición; vuelve a intentarlo");
    }
}
