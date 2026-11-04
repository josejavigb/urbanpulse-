package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.ValidationDomainException;

public class InvalidStaffInboxFilterException extends ValidationDomainException {

    public InvalidStaffInboxFilterException(String filterName) {
        super(filterName, "El filtro " + filterName + " no es válido");
    }
}
