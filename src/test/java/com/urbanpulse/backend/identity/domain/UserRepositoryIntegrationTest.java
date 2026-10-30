package com.urbanpulse.backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class UserRepositoryIntegrationTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuuOjZbqGmeE6P0e8b2r/3n7Yb.6rWrW9e";

    @Autowired
    private UserRepository repository;

    @Test
    void save_thenFindByEmail_returnsTheUser() {
        // given: un correo propio del test, porque la base de datos se comparte entre tests
        String email = uniqueEmail();
        User saved = repository.save(User.register(email, HASH, "Ana Pérez", Role.CITIZEN, Instant.now()));

        // when
        User found = repository.findByEmail(email).orElseThrow();

        // then
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getPasswordHash()).isEqualTo(HASH);
        assertThat(found.getFullName()).isEqualTo("Ana Pérez");
        assertThat(found.getRole()).isEqualTo(Role.CITIZEN);
        assertThat(found.getCreatedAt()).isNotNull();
    }

    @Test
    void save_withRepeatedEmail_violatesUniqueConstraint() {
        // given
        String email = uniqueEmail();
        repository.saveAndFlush(User.register(email, HASH, "Ana", Role.CITIZEN, Instant.now()));

        // when / then
        assertThatThrownBy(() -> repository.saveAndFlush(
                User.register(email, HASH, "Otra Ana", Role.OPERATOR, Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_key");
    }

    private static String uniqueEmail() {
        return UUID.randomUUID() + "@ejemplo.es";
    }
}
