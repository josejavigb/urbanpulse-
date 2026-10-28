package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Ya existe una cuenta con ese correo (spec identity/003).
 */
public class EmailAlreadyRegisteredException extends DomainException {

    public EmailAlreadyRegisteredException() {
        super(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "Ya existe una cuenta con ese correo");
    }
}
