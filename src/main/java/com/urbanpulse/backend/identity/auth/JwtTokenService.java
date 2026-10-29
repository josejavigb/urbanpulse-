package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Emite y valida el token de acceso (ADR-0001, spec identity/003): JWT HS256 de 1 h con sub (id del usuario)
 * y roles, firmado con el secreto de JWT_SECRET.
 */
@Service
public class JwtTokenService {

    public static final Duration EXPIRATION = Duration.ofHours(1);

    // JJWT exige al menos 256 bits para HS256
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final Clock clock;

    @Autowired
    JwtTokenService(@Value("${urbanpulse.jwt.secret:}") String secret) {
        this(secret, Clock.systemUTC());
    }

    // Los mensajes nombran JWT_SECRET, nunca su valor: acaban en el log del arranque
    JwtTokenService(String secret, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno JWT_SECRET (al menos 32 bytes)");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET es demasiado corto: necesita al menos 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.clock = clock;
    }

    public String issue(User user) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("roles", List.of(user.getRole().name()))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(EXPIRATION)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Valida la firma y la caducidad. parseSignedClaims rechaza también los tokens sin firma (alg: none).
     */
    public TokenClaims parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            List<?> roles = claims.get("roles", List.class);
            return new TokenClaims(Long.valueOf(claims.getSubject()),
                    roles == null ? List.of() : roles.stream().map(String::valueOf).toList());
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidTokenException();
        }
    }

    /**
     * Lo que se lee de un token válido.
     */
    public record TokenClaims(Long userId, List<String> roles) {
    }
}
