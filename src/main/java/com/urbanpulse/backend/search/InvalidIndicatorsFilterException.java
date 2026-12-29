package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.ValidationDomainException;

/** Un filtro de los indicadores no válido: 422 VALIDATION_ERROR (spec search/012, criterio 8). */
public class InvalidIndicatorsFilterException extends ValidationDomainException {

    public InvalidIndicatorsFilterException(String filterName) {
        super(filterName, "El filtro " + filterName + " no es válido");
    }
}
