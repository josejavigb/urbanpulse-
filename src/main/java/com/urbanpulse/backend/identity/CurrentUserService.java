package com.urbanpulse.backend.identity;

/**
 * Usuario autenticado de la petición actual (API pública de identity, spec identity/003).
 * Lo obtiene del token de la cabecera Authorization. Sin token, con un token no válido o fuera de una petición
 * HTTP, lanza una excepción que el manejador de errores traduce a 401.
 */
public interface CurrentUserService {

    Long currentUserId();
}
