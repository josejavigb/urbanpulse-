package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.ValidationDomainException;

/** La superviviente no es ninguna de las dos incidencias del candidato: 422 VALIDATION_ERROR (spec search/016). */
public class InvalidMergeSurvivorException extends ValidationDomainException {

    public InvalidMergeSurvivorException() {
        super("survivorIncidentId", "Tiene que ser una de las dos incidencias del candidato");
    }
}
