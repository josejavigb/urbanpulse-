package com.urbanpulse.backend.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Se lanza cuando se comenta una incidencia en estado final (REJECTED o CLOSED, spec incidents/006).
 */
// Provisional: el 409 lo fija @ResponseStatus hasta que P1 añada el manejador ProblemDetail
// (shared/error); entonces se retira la anotación y el manejador usa code().
@ResponseStatus(HttpStatus.CONFLICT)
public class IncidentNotAcceptingCommentsException extends RuntimeException {

    private static final String CODE = "INCIDENT_NOT_ACCEPTING_COMMENTS";

    public IncidentNotAcceptingCommentsException(Long incidentId, IncidentStatus status) {
        super("La incidencia " + incidentId + " está en estado " + status + " y no admite comentarios");
    }

    public String code() {
        return CODE;
    }
}
