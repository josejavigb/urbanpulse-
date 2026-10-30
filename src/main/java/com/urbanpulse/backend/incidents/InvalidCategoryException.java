package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Se lanza cuando la categoría no existe en el catálogo de P1 o está dada de baja (spec incidents/009).
 */
public class InvalidCategoryException extends DomainException {

    public InvalidCategoryException(Long categoryId) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_CATEGORY",
                "La categoría " + categoryId + " no existe o está dada de baja");
    }
}
