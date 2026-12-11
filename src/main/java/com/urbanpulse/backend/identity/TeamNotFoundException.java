package com.urbanpulse.backend.identity;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * No existe ningún equipo con ese id (spec identity/014).
 */
public class TeamNotFoundException extends DomainException {

    public TeamNotFoundException() {
        super(HttpStatus.NOT_FOUND, "TEAM_NOT_FOUND", "El equipo no existe");
    }
}
