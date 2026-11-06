package com.urbanpulse.backend.identity;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El usuario ha iniciado sesión, pero su rol no le permite hacer esta acción (spec identity/005, RF02).
 * Es el 403 común de todos los módulos: no se crean 403 propios. El mensaje no dice qué rol hacía falta.
 */
public class ForbiddenException extends DomainException {

    public ForbiddenException() {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para hacer esta acción");
    }
}
