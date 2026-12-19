package com.urbanpulse.audit.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.slf4j.MDC;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exige la clave de servicio (cabecera X-Service-Key) en /internal/**; el resto de rutas queda abierto.
 * Va justo después de RequestIdFilter para que el 401 lleve X-Request-ID y requestId. Nunca se registra la clave.
 */
@Component
@EnableConfigurationProperties(ServiceKeyProperties.class)
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class ServiceKeyFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Service-Key";

    private final byte[] expectedKey;
    private final JsonMapper jsonMapper;

    ServiceKeyFilter(ServiceKeyProperties properties, JsonMapper jsonMapper) {
        this.expectedKey = properties.serviceKey().getBytes(StandardCharsets.UTF_8);
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !(path.equals("/internal") || path.startsWith("/internal/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String received = request.getHeader(HEADER);
        // Comparación en tiempo constante
        if (received != null && MessageDigest.isEqual(expectedKey, received.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED, "Clave de servicio ausente o no válida");
        problem.setProperty("code", "INVALID_SERVICE_KEY");
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId != null) {
            problem.setProperty("requestId", requestId);
        }
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
