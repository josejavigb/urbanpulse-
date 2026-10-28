package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Ya existe una categoría con ese nombre, sin distinguir mayúsculas (spec identity/006).
 */
public class CategoryNameTakenException extends DomainException {

    public CategoryNameTakenException() {
        super(HttpStatus.CONFLICT, "CATEGORY_NAME_TAKEN", "Ya existe una categoría con ese nombre");
    }
}
