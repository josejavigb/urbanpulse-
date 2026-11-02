package com.urbanpulse.backend.shared;

import org.springframework.http.HttpStatus;

/**
 * Validación semántica de dominio que conserva el formato común VALIDATION_ERROR de la API.
 */
public abstract class ValidationDomainException extends DomainException {

    private final String field;

    protected ValidationDomainException(String field, String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
