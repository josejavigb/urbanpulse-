package com.urbanpulse.backend.shared;

import org.springframework.http.HttpStatus;

/**
 * Excepción base de los errores de dominio (ADR-0008, spec identity/002).
 * El manejador de errores la traduce a ProblemDetail con su estado, su código y su mensaje como detail.
 * Cada módulo la extiende para sus errores; nunca se usa @ResponseStatus.
 */
public abstract class DomainException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected DomainException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
