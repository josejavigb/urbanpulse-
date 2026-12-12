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
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Asignaciones contra PostgreSQL real (spec lifecycle/002, criterios 4 y 15, y decisión 12).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AssignmentRepositoryIntegrationTest {

    // Sin FK, los ids no tienen que existir: cada test usa uno propio para no ver filas de otros
    private static final AtomicLong NEXT_ID = new AtomicLong(80_000);

    @Autowired
    private AssignmentRepository repository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void save_withValidAssignment_isFoundAsTheActiveOne() {
        // given
        long incidentId = NEXT_ID.incrementAndGet();
        Assignment saved = repository.save(Assignment.start(incidentId, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z")));

        // when
        Assignment active = repository.findByIncidentIdAndEndedAtIsNull(incidentId).orElseThrow();

        // then
        assertThat(active.getId()).isEqualTo(saved.getId());
        assertThat(active.getDepartmentId()).isEqualTo(3L);
        assertThat(active.getAssignedBy()).isEqualTo(7L);
        assertThat(active.getTechnicianId()).isNull();
        assertThat(active.getStartedAt()).isEqualTo(Instant.parse("2026-10-30T10:00:00Z"));
        assertThat(active.getEndedAt()).isNull();
    }

    @Test
    void save_withSecondActiveAssignment_isRejectedByTheUniqueIndex() {
        // given (criterio 4)
        long incidentId = NEXT_ID.incrementAndGet();
        repository.save(Assignment.start(incidentId, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z")));

        // when / then
        assertThatThrownBy(() -> repository.saveAndFlush(
                Assignment.start(incidentId, 4L, 7L, Instant.parse("2026-10-30T11:00:00Z"))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("assignments_incident_active_idx");
    }

    @Test
    void save_afterClosingTheActiveOneAndFlushing_keepsOneActive() {
        // given (decisión 4): cerrar la activa, flush y crear la nueva, en una transacción
        long incidentId = NEXT_ID.incrementAndGet();
        Assignment first = repository.save(Assignment.start(incidentId, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z")));
        Instant now = Instant.parse("2026-10-30T11:00:00Z");

        // when
        Assignment second = transactionTemplate.execute(status -> {
            repository.findByIncidentIdAndEndedAtIsNull(incidentId).orElseThrow().end(now);
            repository.flush();
            return repository.saveAndFlush(Assignment.start(incidentId, 4L, 7L, now));
        });

        // then
        assertThat(repository.findById(first.getId()).orElseThrow().getEndedAt()).isEqualTo(now);
        assertThat(repository.findByIncidentIdAndEndedAtIsNull(incidentId)).map(Assignment::getId)
                .contains(second.getId());
    }

    @Test
    void findFirstPageAndAfter_withSeveralAssignments_returnNewestFirst() {
        // given (criterio 15)
        long incidentId = NEXT_ID.incrementAndGet();
        Assignment first = closed(incidentId, "2026-10-30T10:00:00Z");
        Assignment second = closed(incidentId, "2026-10-30T11:00:00Z");
        Assignment third = closed(incidentId, "2026-10-30T12:00:00Z");
        closed(NEXT_ID.incrementAndGet(), "2026-10-30T13:00:00Z");

        // when
        List<Assignment> page = repository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, Limit.of(2));
        Assignment last = page.get(1);
        List<Assignment> next = repository.findByIncidentIdAfter(incidentId, last.getStartedAt(), last.getId(),
                Limit.of(2));

        // then
        assertThat(page).extracting(Assignment::getId).containsExactly(third.getId(), second.getId());
        assertThat(next).extracting(Assignment::getId).containsExactly(first.getId());
    }

    @Test
    void findFirstPageAndAfter_withSameStartedAt_breakTiesById() {
        // given
        long incidentId = NEXT_ID.incrementAndGet();
        Assignment older = closed(incidentId, "2026-10-30T10:00:00Z");
        Assignment newer = closed(incidentId, "2026-10-30T10:00:00Z");

        // when
        List<Assignment> page = repository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, Limit.of(1));
        List<Assignment> next = repository.findByIncidentIdAfter(incidentId, newer.getStartedAt(), newer.getId(),
                Limit.of(1));

        // then
        assertThat(page).extracting(Assignment::getId).containsExactly(newer.getId());
        assertThat(next).extracting(Assignment::getId).containsExactly(older.getId());
    }

    @Test
    void findFirstPage_withMoreAssignmentsThanLimit_appliesLimit() {
        // given
        long incidentId = NEXT_ID.incrementAndGet();
        closed(incidentId, "2026-10-30T10:00:00Z");
        closed(incidentId, "2026-10-30T11:00:00Z");
        closed(incidentId, "2026-10-30T12:00:00Z");

        // when / then
        assertThat(repository.findByIncidentIdOrderByStartedAtDescIdDesc(incidentId, Limit.of(2))).hasSize(2);
    }

    @Test
    void findActiveIncidentIdsByDepartmentId_returnsOnlyActiveOnesOfThatDepartment() {
        // given (decisión 12)
        long department = NEXT_ID.incrementAndGet();
        long otherDepartment = NEXT_ID.incrementAndGet();
        long activeHere = NEXT_ID.incrementAndGet();
        long closedHere = NEXT_ID.incrementAndGet();
        long activeElsewhere = NEXT_ID.incrementAndGet();
        repository.save(Assignment.start(activeHere, department, 7L, Instant.parse("2026-10-30T10:00:00Z")));
        Assignment ended = Assignment.start(closedHere, department, 7L, Instant.parse("2026-10-30T10:00:00Z"));
        ended.end(Instant.parse("2026-10-30T11:00:00Z"));
        repository.save(ended);
        repository.save(Assignment.start(activeElsewhere, otherDepartment, 7L, Instant.parse("2026-10-30T10:00:00Z")));

        // when / then
        assertThat(repository.findActiveIncidentIdsByDepartmentId(department)).containsExactly(activeHere);
    }

    @Test
    void save_withDesignatedTechnician_roundTrips() {
        // given (spec 015, criterio 6)
        long incidentId = NEXT_ID.incrementAndGet();
        repository.save(Assignment.start(incidentId, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z"), 9L, null));

        // when
        Assignment active = repository.findByIncidentIdAndEndedAtIsNull(incidentId).orElseThrow();

        // then
        assertThat(active.getDesignatedTechnicianId()).isEqualTo(9L);
        assertThat(active.getDesignatedTeamId()).isNull();
        assertThat(active.getTechnicianId()).isNull();
    }

    @Test
    void save_withDesignatedTeam_roundTrips() {
        // given (spec 015, parte B)
        long incidentId = NEXT_ID.incrementAndGet();
        repository.save(Assignment.start(incidentId, 3L, 7L, Instant.parse("2026-10-30T10:00:00Z"), null, 5L));

        // when
        Assignment active = repository.findByIncidentIdAndEndedAtIsNull(incidentId).orElseThrow();

        // then
        assertThat(active.getDesignatedTeamId()).isEqualTo(5L);
        assertThat(active.getDesignatedTechnicianId()).isNull();
    }

    @Test
    void insert_withBoth_violatesCheckConstraint() {
        // given (spec 015, "Datos"): la restricción también en la base de datos, sin pasar por la entidad
        long incidentId = NEXT_ID.incrementAndGet();

        // when / then
        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into assignments (incident_id, department_id, assigned_by, started_at,
                                         designated_technician_id, designated_team_id)
                values (?, 3, 7, now(), 9, 5)
                """, incidentId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("assignments_designated_one_check");
    }

    // Cerradas, para poder guardar varias de la misma incidencia sin chocar con el índice único
    private Assignment closed(long incidentId, String startedAt) {
        Assignment assignment = Assignment.start(incidentId, 3L, 7L, Instant.parse(startedAt));
        assignment.end(Instant.parse(startedAt));
        return repository.save(assignment);
    }
}
