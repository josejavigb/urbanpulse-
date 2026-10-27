package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.domain.User;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class JwtCurrentUserServiceTest {

    private static final String SECRET = "secreto-de-prueba-solo-para-los-tests-0123456789";

    private final JwtTokenService tokenService = new JwtTokenService(SECRET, Clock.systemUTC());
    private final JwtCurrentUserService service = new JwtCurrentUserService(tokenService);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void withValidBearerToken_returnsItsUserId() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L)));

        // when / then
        assertThat(service.currentUserId()).isEqualTo(42L);
    }

    @Test
    void withLowercaseBearerScheme_acceptsTheToken() {
        // given
        withAuthorization("bearer " + tokenService.issue(user(42L)));

        // when / then
        assertThat(service.currentUserId()).isEqualTo(42L);
    }

    @Test
    void currentUserRoles_withValidToken_returnsTheRolesOfTheToken() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L, Role.OPERATOR)));

        // when / then
        assertThat(service.currentUserRoles()).containsExactly(Role.OPERATOR);
    }

    @Test
    void currentUserRoles_withoutToken_throwsUnauthenticated() {
        // given
        withAuthorization(null);

        // when / then
        assertThatThrownBy(service::currentUserRoles).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void currentUserRoles_withUnknownRoleInToken_throwsInvalidToken() {
        // given: firmado con nuestro secreto, pero con un rol que no existe
        String token = Jwts.builder()
                .subject("42")
                .claim("roles", List.of("SUPERUSER"))
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();
        withAuthorization("Bearer " + token);

        // when / then
        assertThatThrownBy(service::currentUserRoles).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void requireAnyRole_withOneOfTheRoles_passes() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L, Role.OPERATOR)));

        // when / then
        assertThatCode(() -> service.requireAnyRole(Role.OPERATOR)).doesNotThrowAnyException();
        assertThatCode(() -> service.requireAnyRole(Role.TECHNICIAN, Role.OPERATOR)).doesNotThrowAnyException();
    }

    @Test
    void requireAnyRole_withoutTheRole_throwsForbiddenWithoutNamingIt() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L, Role.CITIZEN)));

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole(Role.OPERATOR))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageNotContaining("OPERATOR");
    }

    @Test
    void requireAnyRole_asAdmin_doesNotInheritOtherRoles() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L, Role.ADMIN)));

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole(Role.OPERATOR)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void requireAnyRole_withoutToken_throwsUnauthenticatedBeforeForbidden() {
        // given
        withAuthorization(null);

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole(Role.OPERATOR)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void requireAnyRole_withMalformedToken_throwsInvalidToken() {
        // given
        withAuthorization("Bearer no-es-un-jwt");

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole(Role.OPERATOR)).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void requireAnyRole_outsideHttpRequest_throwsUnauthenticated() {
        // given: como en un listener de eventos
        RequestContextHolder.resetRequestAttributes();

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole(Role.OPERATOR)).isInstanceOf(UnauthenticatedException.class);
    }

    @Test
    void requireAnyRole_withoutRoles_isAProgrammingError() {
        // given
        withAuthorization("Bearer " + tokenService.issue(user(42L, Role.ADMIN)));

        // when / then
        assertThatThrownBy(() -> service.requireAnyRole()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withoutAuthorizationHeader_throwsUnauthenticated() {
        // given
        withAuthorization(null);

        // when / then
        assertThatThrownBy(service::currentUserId).isInstanceOf(UnauthenticatedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Basic YWxhZGRpbjpvcGVuc2VzYW1l", "Bearer", "Bearer ", "Bearer no-es-un-jwt", "Token abc"})
    void withHeaderThatIsNotAValidBearerToken_throwsInvalidToken(String header) {
        // given
        withAuthorization(header);

        // when / then
        assertThatThrownBy(service::currentUserId).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void outsideHttpRequest_throwsUnauthenticated() {
        // given: sin petición en el hilo, como en un listener de eventos
        RequestContextHolder.resetRequestAttributes();

        // when / then
        assertThatThrownBy(service::currentUserId).isInstanceOf(UnauthenticatedException.class);
    }

    private static void withAuthorization(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (header != null) {
            request.addHeader("Authorization", header);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static User user(Long id) {
        return user(id, Role.CITIZEN);
    }

    private static User user(Long id, Role role) {
        User user = User.register("ana@ejemplo.es", "hash", "Ana", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
