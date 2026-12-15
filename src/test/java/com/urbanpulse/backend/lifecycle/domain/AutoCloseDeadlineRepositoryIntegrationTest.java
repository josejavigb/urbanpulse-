package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plazos de cierre por categoría contra PostgreSQL real (spec lifecycle/017, criterios 1, 2, 5 y 6, y la tabla de
 * "Datos").
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AutoCloseDeadlineRepositoryIntegrationTest {

    // Sin FK, la categoría no tiene que existir: cada test usa una propia para no ver filas de otros
    private static final AtomicLong NEXT_CATEGORY = new AtomicLong(85_000);
    private static final Instant AT = Instant.parse("2026-12-11T10:00:00Z");

    @Autowired
    private AutoCloseDeadlineRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void save_newDeadline_isFoundAgainByCategory() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        repository.save(AutoCloseDeadline.create(categoryId, 15, 9L, AT));

        // when
        AutoCloseDeadline found = repository.findById(categoryId).orElseThrow();

        // then
        assertThat(found.getDays()).isEqualTo(15);
        assertThat(found.getUpdatedBy()).isEqualTo(9L);
        assertThat(found.getUpdatedAt()).isEqualTo(AT);
    }

    @Test
    void save_afterChange_replacesTheDeadline() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        AutoCloseDeadline saved = repository.save(AutoCloseDeadline.create(categoryId, 10, 9L, AT));

        // when
        saved.change(15, 10L, AT.plusSeconds(60));
        repository.save(saved);

        // then
        AutoCloseDeadline found = repository.findById(categoryId).orElseThrow();
        assertThat(found.getDays()).isEqualTo(15);
        assertThat(found.getUpdatedBy()).isEqualTo(10L);
    }

    @Test
    void delete_existingDeadline_removesIt() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        AutoCloseDeadline saved = repository.save(AutoCloseDeadline.create(categoryId, 10, 9L, AT));

        // when
        repository.delete(saved);

        // then
        assertThat(repository.findById(categoryId)).isEmpty();
    }

    @Test
    void findAllByOrderByCategoryIdAsc_withSeveral_returnsThemByCategory() {
        // given: se guardan en desorden
        long first = NEXT_CATEGORY.incrementAndGet();
        long second = NEXT_CATEGORY.incrementAndGet();
        repository.save(AutoCloseDeadline.create(second, 20, 9L, AT));
        repository.save(AutoCloseDeadline.create(first, 30, 9L, AT));

        // when
        List<Long> ids = repository.findAllByOrderByCategoryIdAsc().stream()
                .map(AutoCloseDeadline::getCategoryId)
                .filter(id -> id == first || id == second)
                .toList();

        // then
        assertThat(ids).containsExactly(first, second);
    }

    @Test
    void insert_daysOutsideThreeToNinety_isRejectedByTheTable() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();

        // when / then: la tabla también protege el rango de la decisión 2
        for (int days : new int[] {2, 91}) {
            assertThatThrownBy(() -> jdbc.update("""
                    insert into auto_close_deadlines (category_id, days, updated_by, updated_at)
                    values (?, ?, 9, now())""", categoryId, days))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    @Transactional
    void lockForChange_insideATransaction_takesTheLockWithoutError() {
        // when / then: el bloqueo consultivo funciona también sin fila que bloquear (decisión 11)
        assertThat(repository.lockForChange(NEXT_CATEGORY.incrementAndGet())).isEqualTo(1);
    }
}
