package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** Se lanza al quitar la sugerencia de una categoría que no la tiene (spec lifecycle/012, criterio 5). */
public class PrioritySuggestionNotFoundException extends DomainException {

    public PrioritySuggestionNotFoundException() {
        super(HttpStatus.NOT_FOUND, "PRIORITY_SUGGESTION_NOT_FOUND", "La categoría no tiene prioridad sugerida");
    }
}
