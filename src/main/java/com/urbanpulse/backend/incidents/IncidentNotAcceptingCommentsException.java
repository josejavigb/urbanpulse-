package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se comenta una incidencia en estado final (REJECTED o CLOSED, spec incidents/006).
 */
public class IncidentNotAcceptingCommentsException extends DomainException {

    public IncidentNotAcceptingCommentsException(Long incidentId, IncidentStatus status) {
        super(HttpStatus.CONFLICT, "INCIDENT_NOT_ACCEPTING_COMMENTS",
                "La incidencia " + incidentId + " está en estado " + status + " y no admite comentarios");
    }
}
