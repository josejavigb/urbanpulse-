package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Ya existe un departamento con ese nombre, sin distinguir mayúsculas (spec identity/006).
 */
public class DepartmentNameTakenException extends DomainException {

    public DepartmentNameTakenException() {
        super(HttpStatus.CONFLICT, "DEPARTMENT_NAME_TAKEN", "Ya existe un departamento con ese nombre");
    }
}
