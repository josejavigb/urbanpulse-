package com.urbanpulse.backend.identity;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * Algún id de la lista no existe, no es TECHNICIAN o no tiene el departamento del equipo entre sus departamentos
 * activos (spec identity/014, criterio 9).
 */
public class InvalidTeamMemberException extends DomainException {

    public InvalidTeamMemberException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_TEAM_MEMBER", "Algún miembro no existe, no es técnico o no es del departamento del equipo");
    }
}
