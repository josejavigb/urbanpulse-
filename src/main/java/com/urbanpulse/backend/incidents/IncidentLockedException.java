package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se agota la espera del bloqueo de fila de una incidencia: otra operación la está modificando
 * (spec incidents/007, decisión 3).
 */
public class IncidentLockedException extends DomainException {

    public IncidentLockedException(Long incidentId) {
        super(HttpStatus.CONFLICT, "INCIDENT_LOCKED",
                "Otra operación está modificando la incidencia " + incidentId + "; vuelve a intentarlo");
    }
}
