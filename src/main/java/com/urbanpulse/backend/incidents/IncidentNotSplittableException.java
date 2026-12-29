package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** No se puede separar (spec incidents/018): está en un estado final o solo tiene un reporte. */
public class IncidentNotSplittableException extends DomainException {

    public IncidentNotSplittableException(Long incidentId) {
        super(HttpStatus.CONFLICT, "INCIDENT_NOT_SPLITTABLE",
                "De la incidencia " + incidentId + " no se puede separar un reporte");
    }
}
