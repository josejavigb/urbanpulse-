package com.urbanpulse.backend.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Provisional (D-06): devuelve un id fijo configurable mientras no existe el usuario autenticado.
 * Borrar cuando P1 implemente el JWT.
 */
@Service
class DevCurrentUserService implements CurrentUserService {

    private final Long currentUserId;

    DevCurrentUserService(@Value("${urbanpulse.dev.current-user-id:1}") Long currentUserId) {
        this.currentUserId = currentUserId;
    }

    @Override
    public Long currentUserId() {
        return currentUserId;
    }
}
