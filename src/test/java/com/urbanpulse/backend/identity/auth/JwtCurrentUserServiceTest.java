package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.domain.User;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class JwtCurrentUserServiceTest {

    private final JwtTokenService tokenService =
            new JwtTokenService("secreto-de-prueba-solo-para-los-tests-0123456789", Clock.systemUTC());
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
        User user = User.register("ana@ejemplo.es", "hash", "Ana", Role.CITIZEN, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
