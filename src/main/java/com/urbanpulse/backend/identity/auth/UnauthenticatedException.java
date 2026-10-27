package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * La petición no trae token, o se pide el usuario actual fuera de una petición HTTP (spec identity/003).
 */
public class UnauthenticatedException extends DomainException {

    public UnauthenticatedException() {
        super(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Hace falta iniciar sesión");
    }
}
