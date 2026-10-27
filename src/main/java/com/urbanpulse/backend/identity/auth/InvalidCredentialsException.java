package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Correo o contraseña incorrectos. Mismo mensaje en los dos casos, para no revelar qué correos existen
 * (spec identity/003, criterio 6).
 */
public class InvalidCredentialsException extends DomainException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Correo o contraseña incorrectos");
    }
}
