package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** Solo los técnicos tienen departamentos (spec identity/011). */
public class UserNotTechnicianException extends DomainException {

    public UserNotTechnicianException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "USER_NOT_TECHNICIAN", "Solo los técnicos tienen departamentos");
    }
}
