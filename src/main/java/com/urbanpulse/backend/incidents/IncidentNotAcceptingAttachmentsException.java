package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando se sube un adjunto a una incidencia en estado final (REJECTED o CLOSED, spec incidents/005).
 */
public class IncidentNotAcceptingAttachmentsException extends DomainException {

    public IncidentNotAcceptingAttachmentsException(Long incidentId, IncidentStatus status) {
        super(HttpStatus.CONFLICT, "INCIDENT_NOT_ACCEPTING_ATTACHMENTS",
                "La incidencia " + incidentId + " está en estado " + status + " y no admite adjuntos");
    }
}
