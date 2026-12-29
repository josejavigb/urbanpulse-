package com.urbanpulse.audit;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/** Tokens como los de la aplicación, con un par de claves que solo existe en memoria mientras duran los tests. */
public final class TestTokens {

    private static final KeyPair KEYS = Jwts.SIG.RS256.keyPair().build();

    private TestTokens() {
    }

    public static KeyPair keys() {
        return KEYS;
    }

    /** En Base64 en una línea, uno de los formatos de JWT_PUBLIC_KEY. */
    public static String publicKey() {
        return Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded());
    }

    public static String token(String... roles) {
        return unsigned(roles).signWith(KEYS.getPrivate(), Jwts.SIG.RS256).compact();
    }

    /** Con sus claims pero sin firmar, para fabricar las variantes no válidas. */
    public static JwtBuilder unsigned(String... roles) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject("1")
                .claim("roles", List.of(roles))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)));
    }
}
