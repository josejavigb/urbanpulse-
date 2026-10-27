package com.urbanpulse.backend.identity;

import java.util.Set;

/**
 * Usuario autenticado de la petición actual (API pública de identity, spec identity/003).
 * Lo obtiene del token de la cabecera Authorization. Sin token, con un token no válido o fuera de una petición
 * HTTP, lanza una excepción que el manejador de errores traduce a 401.
 */
public interface CurrentUserService {

    Long currentUserId();

    /**
     * Roles del usuario actual, tal como los lleva el token (issue #22). Hoy cada usuario tiene uno solo.
     * Comprobar el rol de cada endpoint (403) llegará con el issue #42.
     */
    Set<Role> currentUserRoles();
}
