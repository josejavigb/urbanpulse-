package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Usuario actual a partir de la cabecera Authorization: Bearer de la petición (spec identity/003).
 * El token se valida aquí, no en un filtro, para que el 401 salga por el manejador de errores de shared.
 */
@Service
class JwtCurrentUserService implements CurrentUserService {

    private static final String BEARER = "Bearer ";

    private final JwtTokenService tokenService;

    JwtCurrentUserService(JwtTokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    public Long currentUserId() {
        // Fuera de una petición (un listener de eventos, otro hilo) no hay usuario: nunca se devuelve uno por defecto
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            throw new UnauthenticatedException();
        }
        String header = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || header.isBlank()) {
            throw new UnauthenticatedException();
        }
        // El esquema no distingue mayúsculas (RFC 7235): "bearer" también vale
        if (!header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw new InvalidTokenException();
        }
        return tokenService.parse(header.substring(BEARER.length()).strip()).userId();
    }
}
