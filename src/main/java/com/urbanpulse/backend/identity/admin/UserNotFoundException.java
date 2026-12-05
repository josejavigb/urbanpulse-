package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** El usuario no existe (spec identity/011). */
public class UserNotFoundException extends DomainException {

    public UserNotFoundException() {
        super(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "El usuario no existe");
    }
}
