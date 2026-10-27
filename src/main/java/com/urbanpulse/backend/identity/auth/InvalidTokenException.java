package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El token no vale: caducado, con la firma alterada, firmado con otro secreto o mal formado (spec identity/003).
 * El mensaje es siempre el mismo, para no dar pistas de por qué se rechaza.
 */
public class InvalidTokenException extends DomainException {

    public InvalidTokenException() {
        super(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN", "El token de acceso no es válido o ha caducado");
    }
}
