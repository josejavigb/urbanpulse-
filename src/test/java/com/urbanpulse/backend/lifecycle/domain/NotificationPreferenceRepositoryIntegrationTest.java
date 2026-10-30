package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Preferencia de correo contra PostgreSQL real (spec lifecycle/005, criterio 5): el upsert crea la fila o la cambia,
 * y una sola fila por usuario. upsert modifica datos, así que va dentro de una transacción.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NotificationPreferenceRepositoryIntegrationTest {

    // Sin FK, el id del usuario no tiene que existir: cada test usa uno propio para no ver filas de otros
    private static final AtomicLong NEXT_USER = new AtomicLong(160_000);
    private static final Instant T0 = Instant.parse("2026-10-30T10:00:00Z");

    @Autowired
    private NotificationPreferenceRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void upsert_withoutRow_createsIt() {
        // given
        long user = NEXT_USER.incrementAndGet();

        // when
        upsert(user, true, T0);

        // then
        assertThat(repository.findByUserId(user)).hasValueSatisfying(preference -> {
            assertThat(preference.isEmailEnabled()).isTrue();
            assertThat(preference.getUpdatedAt()).isEqualTo(T0);
        });
    }

    @Test
    void upsert_withRow_changesTheValueAndUpdatedAt() {
        // given
        long user = NEXT_USER.incrementAndGet();
        upsert(user, true, T0);

        // when
        upsert(user, false, T0.plusSeconds(60));

        // then
        assertThat(repository.findByUserId(user)).hasValueSatisfying(preference -> {
            assertThat(preference.isEmailEnabled()).isFalse();
            assertThat(preference.getUpdatedAt()).isEqualTo(T0.plusSeconds(60));
        });
        assertThat(rowsFor(user)).isEqualTo(1);
    }

    @Test
    void upsert_sameValueTwice_keepsOneRow() {
        // given: el PUT es idempotente (contrato)
        long user = NEXT_USER.incrementAndGet();

        // when
        upsert(user, true, T0);
        upsert(user, true, T0);

        // then
        assertThat(rowsFor(user)).isEqualTo(1);
        assertThat(repository.findByUserId(user)).hasValueSatisfying(p -> assertThat(p.isEmailEnabled()).isTrue());
    }

    @Test
    void findByUserId_withoutRow_isEmpty() {
        // when / then: sin fila, la preferencia está desactivada (decisión 1); lo decide el servicio
        assertThat(repository.findByUserId(NEXT_USER.incrementAndGet())).isEmpty();
    }

    private void upsert(long user, boolean emailEnabled, Instant updatedAt) {
        new TransactionTemplate(transactionManager)
                .execute(status -> repository.upsert(user, emailEnabled, updatedAt));
    }

    private int rowsFor(long user) {
        return jdbc.queryForObject("select count(*) from notification_preferences where user_id = ?", Integer.class,
                user);
    }
}
