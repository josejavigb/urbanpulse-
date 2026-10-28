package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * No existe ninguna categoría con ese id (spec identity/006).
 */
public class CategoryNotFoundException extends DomainException {

    public CategoryNotFoundException() {
        super(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "La categoría no existe");
    }
}
