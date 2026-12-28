package com.urbanpulse.audit.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Collections;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;

/** Solo el auditor y el administrador leen la auditoría (ADR-0021). */
class AuditReaderInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";
    private static final Set<String> READERS = Set.of("AUDITOR", "ADMIN");

    private final AccessTokenVerifier verifier;

    AuditReaderInterceptor(AccessTokenVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || header.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Hace falta iniciar sesión");
        }
        // El esquema no distingue mayúsculas (RFC 7235)
        if (!header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw AccessTokenVerifier.invalidToken();
        }
        if (Collections.disjoint(verifier.roles(header.substring(BEARER.length()).strip()), READERS)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para hacer esta acción");
        }
        return true;
    }
}
