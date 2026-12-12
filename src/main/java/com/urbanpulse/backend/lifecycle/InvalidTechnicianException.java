package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El técnico designado al asignar no pertenece al departamento elegido: 422 INVALID_TECHNICIAN (spec lifecycle/015).
 */
public class InvalidTechnicianException extends DomainException {

    public InvalidTechnicianException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_TECHNICIAN", "El técnico no pertenece al departamento elegido");
    }
}
