package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Dos asignaciones de la misma incidencia han chocado con el indice unico de asignaciones activas (spec
 * lifecycle/002): se responde 409 en vez de 500.
 */
public class AssignmentConflictException extends DomainException {

    public AssignmentConflictException(Long incidentId) {
        super(HttpStatus.CONFLICT, "ASSIGNMENT_CONFLICT",
                "La incidencia " + incidentId + " se ha asignado a la vez desde otra petición; vuelve a intentarlo");
    }
}
