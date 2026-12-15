package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.ValidationDomainException;

public class InvalidIncidentMapFilterException extends ValidationDomainException {
    public InvalidIncidentMapFilterException(String field) {
        this(field, "El filtro " + field + " no es válido");
    }

    public InvalidIncidentMapFilterException(String field, String message) {
        super(field, message);
    }
}
