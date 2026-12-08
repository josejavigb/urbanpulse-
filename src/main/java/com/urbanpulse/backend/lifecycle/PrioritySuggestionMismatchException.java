package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza al aceptar la sugerencia con una prioridad distinta de la sugerida para la categoría, por ejemplo porque el
 * ADMIN la cambió mientras tanto (spec lifecycle/012, criterio 12).
 */
public class PrioritySuggestionMismatchException extends DomainException {

    public PrioritySuggestionMismatchException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "PRIORITY_SUGGESTION_MISMATCH",
                "La prioridad no coincide con la sugerida para su categoría");
    }
}
