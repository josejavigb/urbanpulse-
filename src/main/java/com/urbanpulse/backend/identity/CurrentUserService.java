package com.urbanpulse.backend.identity;

/**
 * Usuario autenticado de la peticion actual (API publica de identity).
 * Provisional (deuda D-06 de P2): la implementacion real llega con el JWT de P1,
 * que confirmara o renombrara esta interfaz (issue #22).
 */
public interface CurrentUserService {

    Long currentUserId();
}
