package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** Se lanza al quitar el plazo de cierre de una categoría que no lo tiene (spec lifecycle/017, criterio 5). */
public class AutoCloseDeadlineNotFoundException extends DomainException {

    public AutoCloseDeadlineNotFoundException() {
        super(HttpStatus.NOT_FOUND, "AUTO_CLOSE_DEADLINE_NOT_FOUND", "La categoría no tiene plazo de cierre propio");
    }
}
