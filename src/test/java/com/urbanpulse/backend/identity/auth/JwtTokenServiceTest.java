package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Emisión y validación del token con RS256 (spec identity/003 y spec identity/015, criterios 1, 3, 4 y 5).
 */
class JwtTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-27T09:00:00Z");

    private static JwtKeys keys;
    private static JwtKeys otherKeys;

    private final JwtTokenService service = serviceAt(NOW);

    @BeforeAll
    static void generateKeys() throws NoSuchAlgorithmException {
        keys = keysOf(rsa());
        otherKeys = keysOf(rsa());
    }

    @Test
    void issue_thenParse_returnsUserIdAndRoles() {
        // when
        String token = service.issue(user(42L, Role.OPERATOR));

        // then
        assertThat(service.parse(token)).isEqualTo(new JwtTokenService.TokenClaims(42L, List.of("OPERATOR")));
    }

    @Test
    void issue_signsWithRs256AndKeepsTheSameClaims() {
        // when
        String token = service.issue(user(42L, Role.CITIZEN));

        // then: se lee sin validar la firma, solo para ver la cabecera y los claims
        String header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        long iat = NOW.getEpochSecond();
        assertThat(header).isEqualTo("{\"alg\":\"RS256\"}");
        assertThat(payload).contains("\"sub\":\"42\"", "\"roles\":[\"CITIZEN\"]",
                "\"iat\":" + iat, "\"exp\":" + (iat + 3600));
    }

    @Test
    void parse_expiredToken_throwsInvalidToken() {
        // given: un token emitido hace 1 h y 1 s
        String token = serviceAt(NOW.minusSeconds(3601)).issue(user(42L, Role.CITIZEN));

        // when / then
        assertThatThrownBy(() -> service.parse(token)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parse_tokenJustBeforeExpiration_isValid() {
        // given: emitido hace 59 min 59 s
        String token = serviceAt(NOW.minusSeconds(3599)).issue(user(42L, Role.CITIZEN));

        // when / then
        assertThat(service.parse(token).userId()).isEqualTo(42L);
    }

    @Test
    void parse_tokenWithAlteredPayload_throwsInvalidToken() {
        // given: se cambia el usuario y el rol pero se conserva la firma original
        String[] parts = service.issue(user(42L, Role.CITIZEN)).split("\\.");
        String forged = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"1\",\"roles\":[\"ADMIN\"],\"iat\":" + NOW.getEpochSecond()
                        + ",\"exp\":" + (NOW.getEpochSecond() + 3600) + "}").getBytes(StandardCharsets.UTF_8));

        // when / then
        assertThatThrownBy(() -> service.parse(parts[0] + "." + forged + "." + parts[2]))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parse_tokenSignedWithAnotherRsaKey_throwsInvalidToken() {
        // given: criterio 3
        JwtTokenService other = new JwtTokenService(otherKeys, Clock.fixed(NOW, ZoneOffset.UTC));

        // when / then
        assertThatThrownBy(() -> service.parse(other.issue(user(42L, Role.ADMIN))))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parse_hs256Token_throwsInvalidToken() {
        // given: un token como los de antes del cambio, firmado con un secreto HS256 (criterio 4)
        String hs256 = Jwts.builder()
                .subject("42").claim("roles", List.of("ADMIN"))
                .issuedAt(Date.from(NOW)).expiration(Date.from(NOW.plusSeconds(3600)))
                .signWith(Keys.hmacShaKeyFor("secreto-de-prueba-solo-para-los-tests-0123456789"
                        .getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        // when / then
        assertThatThrownBy(() -> service.parse(hs256)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parse_unsignedToken_throwsInvalidToken() {
        // given: un JWT con alg "none"
        String unsigned = Jwts.builder().subject("1").claim("roles", List.of("ADMIN")).compact();

        // when / then
        assertThatThrownBy(() -> service.parse(unsigned)).isInstanceOf(InvalidTokenException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "no-es-un-jwt", "a.b.c", "   "})
    void parse_malformedToken_throwsInvalidToken(String token) {
        // when / then
        assertThatThrownBy(() -> service.parse(token)).isInstanceOf(InvalidTokenException.class);
    }

    private static JwtTokenService serviceAt(Instant now) {
        return new JwtTokenService(keys, Clock.fixed(now, ZoneOffset.UTC));
    }

    private static KeyPair rsa() throws NoSuchAlgorithmException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static JwtKeys keysOf(KeyPair pair) {
        return new JwtKeys((RSAPrivateKey) pair.getPrivate(), (RSAPublicKey) pair.getPublic());
    }

    private static User user(Long id, Role role) {
        User user = User.register("ana@ejemplo.es", "hash", "Ana", role, NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
