package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * No existe ningún departamento con ese id (spec identity/006).
 */
public class DepartmentNotFoundException extends DomainException {

    public DepartmentNotFoundException() {
        super(HttpStatus.NOT_FOUND, "DEPARTMENT_NOT_FOUND", "El departamento no existe");
    }
}
