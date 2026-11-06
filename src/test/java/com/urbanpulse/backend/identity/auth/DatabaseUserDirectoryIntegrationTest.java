package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * El correo de un usuario para otros módulos (spec identity/009, criterios 1 a 3). Cada test se deshace al terminar.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DatabaseUserDirectoryIntegrationTest {

    @Autowired
    private UserDirectory directory;

    @Autowired
    private UserRepository users;

    @Test
    void emailOf_registeredUser_returnsNormalizedEmail() {
        // given: se registra con espacios y mayúsculas
        Long id = users.saveAndFlush(User.register("  Persona@Ejemplo.ES ", "hash", "Persona", Role.CITIZEN,
                Instant.now())).getId();

        // when / then: criterio 1
        assertThat(directory.emailOf(id)).contains("persona@ejemplo.es");
    }

    @Test
    void emailOf_unknownIdOrNull_isEmpty() {
        // when / then: criterio 2
        assertThat(directory.emailOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.emailOf(null)).isEmpty();
    }

    @Test
    void emailOf_outsideAnHttpRequest_works() {
        // given: como desde un listener, sin petición en curso. El test web de Spring crea una petición simulada en
        // cada test; se quita aquí (Spring la limpia al terminar)
        Long id = users.saveAndFlush(User.register("listener@ejemplo.es", "hash", "Listener", Role.OPERATOR,
                Instant.now())).getId();
        RequestContextHolder.resetRequestAttributes();
        assertThat(RequestContextHolder.getRequestAttributes()).isNull();

        // when / then: criterio 3, no lee el usuario actual ni exige rol
        assertThat(directory.emailOf(id)).contains("listener@ejemplo.es");
    }
}
