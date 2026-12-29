package com.urbanpulse.audit.web;

import org.springframework.http.HttpStatus;

/** Error previsto de la API: lleva el estado y el code del ProblemDetail (ADR-0008). */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() {
        return status;
    }

    String code() {
        return code;
    }
}
