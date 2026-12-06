package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * Se lanza cuando no existe una incidencia con el id pedido.
 */
public class IncidentNotFoundException extends DomainException {

    public IncidentNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "No existe la incidencia " + id);
    }

    // Sin el UUID en el mensaje: DD-001 §7.5 no permite escribirlo en los logs
    public IncidentNotFoundException(UUID incidentUuid) {
        super(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "No existe la incidencia");
    }
}
