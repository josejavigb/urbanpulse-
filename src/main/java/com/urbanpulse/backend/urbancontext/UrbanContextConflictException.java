package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** Otro operador ha confirmado una selección sobre la misma versión del contexto. */
public class UrbanContextConflictException extends DomainException {
    public UrbanContextConflictException() {
        super(HttpStatus.CONFLICT, "URBAN_CONTEXT_CONFLICT",
                "El contexto ha cambiado; vuelve a consultarlo antes de seleccionar el activo");
    }
}
