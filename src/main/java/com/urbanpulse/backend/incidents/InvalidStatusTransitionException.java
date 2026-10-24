package com.urbanpulse.backend.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Se lanza cuando se pide un cambio de estado que la tabla de transiciones no permite.
 */
// Provisional: el 409 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
// (shared/error); entonces se retira la anotación y el manejador usa code().
@ResponseStatus(HttpStatus.CONFLICT)
public class InvalidStatusTransitionException extends RuntimeException {

    private static final String CODE = "INVALID_STATUS_TRANSITION";

    public InvalidStatusTransitionException(IncidentStatus from, IncidentStatus to) {
        super("No se puede pasar de " + from + " a " + to);
    }

    public String code() {
        return CODE;
    }
}
