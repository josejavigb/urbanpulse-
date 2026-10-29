package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class JwtTokenServiceTest {

    private static final String SECRET = "secreto-de-prueba-solo-para-los-tests-0123456789";
    private static final Instant NOW = Instant.parse("2026-10-27T09:00:00Z");

    private final JwtTokenService service = new JwtTokenService(SECRET, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void issue_thenParse_returnsUserIdAndRoles() {
        // when
        String token = service.issue(user(42L, Role.OPERATOR));

        // then
        assertThat(service.parse(token)).isEqualTo(new JwtTokenService.TokenClaims(42L, List.of("OPERATOR")));
    }

    @Test
    void issue_setsIssuedAtAndExpirationOneHourLater() {
        // when
        String token = service.issue(user(42L, Role.CITIZEN));

        // then: se lee sin validar la firma, solo para ver los claims
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        long iat = NOW.getEpochSecond();
        assertThat(payload).contains("\"sub\":\"42\"", "\"roles\":[\"CITIZEN\"]",
                "\"iat\":" + iat, "\"exp\":" + (iat + 3600));
        assertThat(token.split("\\.")[0]).isEqualTo(
                Base64.getUrlEncoder().withoutPadding().encodeToString(
                        "{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parse_expiredToken_throwsInvalidToken() {
        // given: un token emitido hace 1 h y 1 s
        JwtTokenService past = new JwtTokenService(SECRET, Clock.fixed(NOW.minusSeconds(3601), ZoneOffset.UTC));
        String token = past.issue(user(42L, Role.CITIZEN));

        // when / then
        assertThatThrownBy(() -> service.parse(token)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void parse_tokenJustBeforeExpiration_isValid() {
        // given: emitido hace 59 min 59 s
        JwtTokenService past = new JwtTokenService(SECRET, Clock.fixed(NOW.minusSeconds(3599), ZoneOffset.UTC));

        // when / then
        assertThat(service.parse(past.issue(user(42L, Role.CITIZEN))).userId()).isEqualTo(42L);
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
    void parse_tokenSignedWithAnotherSecret_throwsInvalidToken() {
        // given
        JwtTokenService other = new JwtTokenService("otro-secreto-distinto-de-al-menos-32-bytes!!",
                Clock.fixed(NOW, ZoneOffset.UTC));

        // when / then
        assertThatThrownBy(() -> service.parse(other.issue(user(42L, Role.ADMIN))))
                .isInstanceOf(InvalidTokenException.class);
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

    private static User user(Long id, Role role) {
        User user = User.register("ana@ejemplo.es", "hash", "Ana", role, NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
