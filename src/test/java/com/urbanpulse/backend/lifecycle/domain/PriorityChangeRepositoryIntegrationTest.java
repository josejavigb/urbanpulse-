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
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Historial de prioridad contra PostgreSQL real (spec lifecycle/004, criterio 7).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PriorityChangeRepositoryIntegrationTest {

    // Sin FK, el id de la incidencia no tiene que existir: cada test usa uno propio para no ver filas de otros
    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(90_000);

    @Autowired
    private PriorityChangeRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void save_withoutPreviousPriority_isFoundAgain() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        PriorityChange saved = repository.save(PriorityChange.record(incidentId, 7L, null, IncidentPriority.HIGH,
                "Afecta al tráfico", false, Instant.parse("2026-10-30T10:00:00Z")));

        // when
        PriorityChange found = repository.findById(saved.getId()).orElseThrow();

        // then
        assertThat(found.getOldPriority()).isNull();
        assertThat(found.getNewPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(found.getReason()).isEqualTo("Afecta al tráfico");
        assertThat(found.getCreatedAt()).isEqualTo(Instant.parse("2026-10-30T10:00:00Z"));
    }

    @Test
    void save_withAssistedTrue_isFoundAgainAssisted() {
        // given: cambio que acepta la sugerencia (spec lifecycle/012, criterio 11)
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        PriorityChange saved = repository.save(PriorityChange.record(incidentId, 7L, null, IncidentPriority.HIGH,
                "Afecta al tráfico", true, Instant.parse("2026-10-30T10:00:00Z")));

        // when
        PriorityChange found = repository.findById(saved.getId()).orElseThrow();

        // then
        assertThat(found.isAssisted()).isTrue();
    }

    @Test
    void findById_withRowInsertedWithoutAssisted_readsAssistedFalse() {
        // given: una fila como las anteriores a la migración, sin la columna assisted (spec lifecycle/012, criterio 18)
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        jdbc.update("""
                INSERT INTO priority_changes (incident_id, actor_id, old_priority, new_priority, reason, created_at)
                VALUES (?, 7, NULL, 'HIGH', 'Afecta al tráfico', '2026-10-30T10:00:00Z')""", incidentId);

        // when
        List<PriorityChange> found = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(1));

        // then
        assertThat(found).singleElement().satisfies(change -> assertThat(change.isAssisted()).isFalse());
    }

    @Test
    void findFirstPageAndAfter_withSeveralChanges_returnNewestFirst() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        PriorityChange first = save(incidentId, "2026-10-30T10:00:00Z");
        PriorityChange second = save(incidentId, "2026-10-30T11:00:00Z");
        PriorityChange third = save(incidentId, "2026-10-30T12:00:00Z");
        save(NEXT_INCIDENT.incrementAndGet(), "2026-10-30T13:00:00Z");

        // when
        List<PriorityChange> page = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(2));
        PriorityChange last = page.get(1);
        List<PriorityChange> next = repository.findByIncidentIdAfter(incidentId, last.getCreatedAt(), last.getId(),
                Limit.of(2));

        // then
        assertThat(page).extracting(PriorityChange::getId).containsExactly(third.getId(), second.getId());
        assertThat(next).extracting(PriorityChange::getId).containsExactly(first.getId());
    }

    @Test
    void findFirstPageAndAfter_withSameCreatedAt_breakTiesById() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        PriorityChange older = save(incidentId, "2026-10-30T10:00:00Z");
        PriorityChange newer = save(incidentId, "2026-10-30T10:00:00Z");

        // when
        List<PriorityChange> page = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(1));
        List<PriorityChange> next = repository.findByIncidentIdAfter(incidentId, newer.getCreatedAt(), newer.getId(),
                Limit.of(1));

        // then
        assertThat(page).extracting(PriorityChange::getId).containsExactly(newer.getId());
        assertThat(next).extracting(PriorityChange::getId).containsExactly(older.getId());
    }

    private PriorityChange save(long incidentId, String createdAt) {
        return repository.save(PriorityChange.record(incidentId, 7L, IncidentPriority.LOW, IncidentPriority.HIGH,
                "Afecta al tráfico", false, Instant.parse(createdAt)));
    }
}
