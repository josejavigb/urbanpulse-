package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** La vista contextual y la asociación son operaciones del operador (RF24). */
public class UrbanContextForbiddenException extends DomainException {
    public UrbanContextForbiddenException() {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", "Se requiere el rol de operador para consultar o asociar el contexto urbano");
    }
}
