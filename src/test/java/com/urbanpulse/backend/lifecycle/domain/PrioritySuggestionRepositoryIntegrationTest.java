package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentPriority;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Sugerencias de prioridad por categoría contra PostgreSQL real (spec lifecycle/012, criterios 1, 2, 5 y 6).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PrioritySuggestionRepositoryIntegrationTest {

    // Sin FK, la categoría no tiene que existir: cada test usa una propia para no ver filas de otros
    private static final AtomicLong NEXT_CATEGORY = new AtomicLong(80_000);

    @Autowired
    private PrioritySuggestionRepository repository;

    @Test
    void save_newSuggestion_isFoundAgainByCategory() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        repository.save(PrioritySuggestion.create(categoryId, IncidentPriority.HIGH, 9L,
                Instant.parse("2026-12-06T10:00:00Z")));

        // when
        PrioritySuggestion found = repository.findById(categoryId).orElseThrow();

        // then
        assertThat(found.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(found.getUpdatedBy()).isEqualTo(9L);
        assertThat(found.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-06T10:00:00Z"));
    }

    @Test
    void save_afterChange_replacesTheSuggestion() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        PrioritySuggestion saved = repository.save(PrioritySuggestion.create(categoryId, IncidentPriority.MEDIUM, 9L,
                Instant.parse("2026-12-06T10:00:00Z")));

        // when
        saved.change(IncidentPriority.HIGH, 10L, Instant.parse("2026-12-06T11:00:00Z"));
        repository.save(saved);

        // then
        PrioritySuggestion found = repository.findById(categoryId).orElseThrow();
        assertThat(found.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(found.getUpdatedBy()).isEqualTo(10L);
    }

    @Test
    void delete_existingSuggestion_removesIt() {
        // given
        long categoryId = NEXT_CATEGORY.incrementAndGet();
        PrioritySuggestion saved = repository.save(PrioritySuggestion.create(categoryId, IncidentPriority.HIGH, 9L,
                Instant.parse("2026-12-06T10:00:00Z")));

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
        save(second);
        save(first);

        // when
        List<Long> ids = repository.findAllByOrderByCategoryIdAsc().stream()
                .map(PrioritySuggestion::getCategoryId)
                .filter(id -> id == first || id == second)
                .toList();

        // then
        assertThat(ids).containsExactly(first, second);
    }

    private void save(long categoryId) {
        repository.save(PrioritySuggestion.create(categoryId, IncidentPriority.LOW, 9L,
                Instant.parse("2026-12-06T10:00:00Z")));
    }
}
