package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * La unión no se puede hacer (spec incidents/018): solo se absorbe una incidencia en REPORTED o VALIDATED, la
 * superviviente no puede estar en un estado final y ninguna de las dos puede estar ya absorbida.
 */
public class IncidentNotMergeableException extends DomainException {

    public IncidentNotMergeableException(Long survivorId, Long absorbedId) {
        super(HttpStatus.CONFLICT, "INCIDENT_NOT_MERGEABLE",
                "La incidencia " + absorbedId + " no se puede unir en la incidencia " + survivorId);
    }
}
