package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El departamento de la categoría no existe o está dado de baja (spec identity/006).
 */
public class InvalidDepartmentException extends DomainException {

    public InvalidDepartmentException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_DEPARTMENT", "El departamento no existe o está dado de baja");
    }
}
