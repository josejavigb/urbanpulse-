package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El equipo designado al asignar no está disponible en el departamento elegido (no existe, está de baja, es de otro
 * departamento o no tiene miembros): 422 INVALID_TEAM (spec lifecycle/015, parte B).
 */
public class InvalidTeamException extends DomainException {

    public InvalidTeamException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_TEAM",
                "El equipo no está disponible en el departamento elegido");
    }
}
