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

    /**
     * Exige que el usuario actual tenga al menos uno de estos roles (spec identity/005). Se llama en el servicio,
     * al empezar la acción. Sin token o con un token no válido: 401. Sin ninguno de los roles: 403 FORBIDDEN.
     * ADMIN no hereda los permisos de los demás roles: si una acción la puede hacer, se pone en la lista.
     * Abstracto a propósito: un @MockitoBean no hace nada al llamarlo, así que los tests pasan la comprobación
     * sin configurar nada.
     */
    void requireAnyRole(Role... roles);
}
