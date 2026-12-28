package com.urbanpulse.audit.web;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;

/** Comprueba el token de acceso solo con la clave pública: puede verificarlo, pero no emitirlo (ADR-0024). */
class AccessTokenVerifier {

    private final JwtParser parser;

    AccessTokenVerifier(JwtPublicKeyProperties properties) {
        this.parser = Jwts.parser().verifyWith(properties.rsaPublicKey()).build();
    }

    Set<String> roles(String token) {
        try {
            Jws<Claims> jws = parser.parseSignedClaims(token);
            // La clave pública también daría por buenas RS384 y RS512, y un token sin caducidad valdría siempre
            if (!Jwts.SIG.RS256.getId().equals(jws.getHeader().getAlgorithm())
                    || jws.getPayload().getExpiration() == null) {
                throw invalidToken();
            }
            // Como en la aplicación, el sujeto es el id del usuario
            Long.parseLong(jws.getPayload().getSubject());
            return asRoles(jws.getPayload().get("roles"));
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // Un claim con forma rara no siempre sale como JwtException, y no debe acabar en 500
            throw invalidToken();
        }
    }

    private static Set<String> asRoles(Object claim) {
        if (claim == null) {
            return Set.of();
        }
        if (claim instanceof List<?> list && list.stream().allMatch(String.class::isInstance)) {
            return list.stream().map(String.class::cast).collect(Collectors.toUnmodifiableSet());
        }
        throw invalidToken();
    }

    static ApiException invalidToken() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TOKEN",
                "El token de acceso no es válido o ha caducado");
    }
}
