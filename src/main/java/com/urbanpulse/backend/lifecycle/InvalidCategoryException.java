package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza al fijar una sugerencia para una categoría que no existe o está dada de baja (spec lifecycle/012, criterio
 * 3). Mismo code que usa incidents para una categoría no válida.
 */
public class InvalidCategoryException extends DomainException {

    public InvalidCategoryException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_CATEGORY", "La categoría no existe o está dada de baja");
    }
}
