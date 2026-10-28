package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El departamento tiene categorías activas y no se puede dar de baja: antes hay que moverlas o darlas de baja
 * (spec identity/006).
 */
public class DepartmentInUseException extends DomainException {

    public DepartmentInUseException() {
        super(HttpStatus.CONFLICT, "DEPARTMENT_IN_USE",
                "El departamento tiene categorías activas: muévelas o dalas de baja antes");
    }
}
