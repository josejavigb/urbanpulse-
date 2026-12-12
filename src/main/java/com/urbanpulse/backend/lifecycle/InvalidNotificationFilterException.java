package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.shared.ValidationDomainException;

/**
 * Un filtro del listado de avisos que no se puede aplicar (spec lifecycle/019, decisión 5): 422 VALIDATION_ERROR con
 * su campo en errors[].
 */
public class InvalidNotificationFilterException extends ValidationDomainException {

    public InvalidNotificationFilterException(String field, String message) {
        super(field, message);
    }
}
