package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza al aceptar la sugerencia de una incidencia sin categoría o con una categoría sin sugerencia (spec
 * lifecycle/012, criterio 13).
 */
public class PrioritySuggestionUnavailableException extends DomainException {

    public PrioritySuggestionUnavailableException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "PRIORITY_SUGGESTION_UNAVAILABLE",
                "La incidencia no tiene una prioridad sugerida que aceptar");
    }
}
