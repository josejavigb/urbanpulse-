package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.EnumSet;
import java.util.Set;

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
        return currentClaims().userId();
    }

    @Override
    public Set<Role> currentUserRoles() {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        try {
            currentClaims().roles().forEach(role -> roles.add(Role.valueOf(role)));
        } catch (IllegalArgumentException e) {
            // Un rol que no conocemos (por ejemplo, de un token emitido antes de retirar ese rol) invalida el token
            throw new InvalidTokenException();
        }
        return roles;
    }

    @Override
    public void requireAnyRole(Role... roles) {
        if (roles == null || roles.length == 0) {
            throw new IllegalArgumentException("requireAnyRole necesita al menos un rol");
        }
        // currentUserRoles da antes el 401 si no hay token o no vale
        Set<Role> current = currentUserRoles();
        for (Role role : roles) {
            if (current.contains(role)) {
                return;
            }
        }
        throw new ForbiddenException();
    }

    private JwtTokenService.TokenClaims currentClaims() {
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
        return tokenService.parse(header.substring(BEARER.length()).strip());
    }
}
