package com.urbanpulse.audit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.audit.TestTokens;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

class AccessTokenVerifierTest {

    private final AccessTokenVerifier verifier =
            new AccessTokenVerifier(new JwtPublicKeyProperties(TestTokens.publicKey()));

    private static final PrivateKey PRIVATE = TestTokens.keys().getPrivate();

    @Test
    void validTokenGivesItsRoles() {
        assertThat(verifier.roles(TestTokens.token("AUDITOR", "ADMIN"))).containsExactlyInAnyOrder("AUDITOR", "ADMIN");
    }

    @Test
    void tokenWithoutRolesGivesNone() {
        String token = Jwts.builder().subject("1").expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(PRIVATE, Jwts.SIG.RS256).compact();

        assertThat(verifier.roles(token)).isEmpty();
    }

    static Stream<Arguments> invalidTokens() {
        String[] valid = TestTokens.token("CITIZEN").split("\\.");
        String adminPayload = TestTokens.token("ADMIN").split("\\.")[1];
        return Stream.of(
                Arguments.of("caducado", signed(TestTokens.unsigned("ADMIN")
                        .expiration(Date.from(Instant.now().minusSeconds(60))))),
                Arguments.of("sin caducidad", signed(TestTokens.unsigned("ADMIN").expiration(null))),
                Arguments.of("alterado", valid[0] + "." + adminPayload + "." + valid[2]),
                Arguments.of("de otra clave", TestTokens.unsigned("ADMIN")
                        .signWith(Jwts.SIG.RS256.keyPair().build().getPrivate(), Jwts.SIG.RS256).compact()),
                // El ataque clásico: la clave pública, que no es secreta, usada como secreto HMAC
                Arguments.of("HS256 con la clave pública", TestTokens.unsigned("ADMIN")
                        .signWith(Keys.hmacShaKeyFor(TestTokens.keys().getPublic().getEncoded()), Jwts.SIG.HS256)
                        .compact()),
                Arguments.of("HS256 con la clave pública en texto", TestTokens.unsigned("ADMIN")
                        .signWith(Keys.hmacShaKeyFor(TestTokens.publicKey().getBytes(StandardCharsets.UTF_8)),
                                Jwts.SIG.HS256)
                        .compact()),
                Arguments.of("RS512", TestTokens.unsigned("ADMIN").signWith(PRIVATE, Jwts.SIG.RS512).compact()),
                Arguments.of("sin firma", TestTokens.unsigned("ADMIN").compact()),
                Arguments.of("roles como texto", signed(TestTokens.unsigned().claim("roles", "ADMIN"))),
                Arguments.of("roles como objeto", signed(TestTokens.unsigned().claim("roles", Map.of("a", 1)))),
                Arguments.of("rol numérico", signed(TestTokens.unsigned().claim("roles", List.of(1)))),
                Arguments.of("exp que no es fecha", rawSigned("{\"roles\":[\"ADMIN\"],\"exp\":\"mañana\"}")),
                Arguments.of("sub que no es un id", rawSigned("{\"sub\":{},\"roles\":[\"ADMIN\"],\"exp\":4102444800}")),
                Arguments.of("contenido que no es JSON", rawSigned("hola")),
                Arguments.of("texto cualquiera", "no-es-un-token"),
                Arguments.of("vacío", ""));
    }

    private static String signed(JwtBuilder builder) {
        return builder.signWith(PRIVATE, Jwts.SIG.RS256).compact();
    }

    private static String rawSigned(String payload) {
        return Jwts.builder().content(payload.getBytes(StandardCharsets.UTF_8))
                .signWith(PRIVATE, Jwts.SIG.RS256).compact();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTokens")
    void invalidTokenGives401(String name, String token) {
        assertThatThrownBy(() -> verifier.roles(token))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.code()).isEqualTo("INVALID_TOKEN");
                });
    }

    @Test
    void publicKeyIsReadFromPemAlsoWithWrittenLineBreaks() {
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'})
                        .encodeToString(TestTokens.keys().getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";

        for (String value : List.of(pem, pem.replace("\n", "\\n"))) {
            AccessTokenVerifier fromPem = new AccessTokenVerifier(new JwtPublicKeyProperties(value));
            assertThat(fromPem.roles(TestTokens.token("AUDITOR"))).containsExactly("AUDITOR");
        }
    }
}
