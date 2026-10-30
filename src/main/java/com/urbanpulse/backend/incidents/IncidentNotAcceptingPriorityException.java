package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se pide cambiar la prioridad de una incidencia en un estado final (REJECTED o CLOSED, spec
 * lifecycle/004, decision 4).
 */
public class IncidentNotAcceptingPriorityException extends DomainException {

    public IncidentNotAcceptingPriorityException(Long incidentId, IncidentStatus status) {
        super(HttpStatus.CONFLICT, "INCIDENT_NOT_ACCEPTING_PRIORITY",
                "La incidencia " + incidentId + " está en " + status + " y no admite cambios de prioridad");
    }
}
