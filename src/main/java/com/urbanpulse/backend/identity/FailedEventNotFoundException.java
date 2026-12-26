package com.urbanpulse.backend.identity;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * No hay ningún evento fallido con ese destino y ese eventId (spec shared/004, criterio 16).
 */
public class FailedEventNotFoundException extends DomainException {

    public FailedEventNotFoundException() {
        super(HttpStatus.NOT_FOUND, "FAILED_EVENT_NOT_FOUND", "El evento fallido no existe");
    }
}
