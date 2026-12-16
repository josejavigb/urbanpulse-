package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Emite y valida el token de acceso (ADR-0001, spec identity/003): JWT de 1 h con sub (id del usuario) y roles.
 * Se firma con RS256 y la clave privada de JWT_PRIVATE_KEY, y se valida con la pública de JWT_PUBLIC_KEY
 * (ADR-0024, spec identity/015): quien solo tiene la pública puede verificar un token, pero no emitirlo.
 */
@Service
public class JwtTokenService {

    public static final Duration EXPIRATION = Duration.ofHours(1);

    private final JwtKeys keys;
    private final Clock clock;

    @Autowired
    JwtTokenService(@Value("${urbanpulse.jwt.private-key:}") String privateKey,
                    @Value("${urbanpulse.jwt.public-key:}") String publicKey,
                    @Value("${JWT_SECRET:}") String legacySecret) {
        this(keysFrom(privateKey, publicKey, legacySecret), Clock.systemUTC());
    }

    JwtTokenService(JwtKeys keys, Clock clock) {
        this.keys = keys;
        this.clock = clock;
    }

    // Quien venga de la versión con HS256 tendrá aún JWT_SECRET: se le dice qué hacer, sin mostrar su valor
    private static JwtKeys keysFrom(String privateKey, String publicKey, String legacySecret) {
        boolean noKeys = (privateKey == null || privateKey.isBlank()) && (publicKey == null || publicKey.isBlank());
        if (noKeys && legacySecret != null && !legacySecret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET ya no se usa: los tokens se firman con RS256 (ADR-0024). "
                    + "Define JWT_PRIVATE_KEY y JWT_PUBLIC_KEY; genera el par con: node scripts/jwt-keys.mjs");
        }
        return JwtKeys.from(privateKey, publicKey);
    }

    public String issue(User user) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("roles", List.of(user.getRole().name()))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(EXPIRATION)))
                .signWith(keys.privateKey(), Jwts.SIG.RS256)
                .compact();
    }

    /**
     * Valida la firma y la caducidad. parseSignedClaims rechaza también los tokens sin firma (alg: none).
     */
    public TokenClaims parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(keys.publicKey())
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
