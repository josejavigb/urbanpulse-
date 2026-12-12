package com.urbanpulse.backend.identity;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Ya existe un equipo con ese nombre en el mismo departamento, activo o de baja, sin distinguir mayúsculas (spec
 * identity/014).
 */
public class TeamNameTakenException extends DomainException {

    public TeamNameTakenException() {
        super(HttpStatus.CONFLICT, "TEAM_NAME_TAKEN", "Ya existe un equipo con ese nombre en el departamento");
    }
}
