package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se pide un cambio de estado que la tabla de transiciones no permite.
 */
public class InvalidStatusTransitionException extends DomainException {

    public InvalidStatusTransitionException(IncidentStatus from, IncidentStatus to) {
        super(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION", "No se puede pasar de " + from + " a " + to);
    }
}
