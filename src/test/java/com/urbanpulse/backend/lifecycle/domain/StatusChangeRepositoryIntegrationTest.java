package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentStatus;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.annotation.Transactional;

/**
 * Historial de cambios de estado contra PostgreSQL real (spec lifecycle/001, criterio 6) y fechas del relleno del
 * panel (spec lifecycle/013).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StatusChangeRepositoryIntegrationTest {

    // Sin FK, el id de la incidencia no tiene que existir: cada test usa uno propio para no ver filas de otros
    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(70_000);

    @Autowired
    private StatusChangeRepository repository;

    @Autowired
    private AssignmentRepository assignmentRepository;

    @Test
    void save_withValidChange_isFoundAgain() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        StatusChange saved = repository.save(StatusChange.record(incidentId, 7L, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, "Datos completos", Instant.parse("2026-10-28T17:00:00Z")));

        // when
        StatusChange found = repository.findById(saved.getId()).orElseThrow();

        // then
        assertThat(found.getIncidentId()).isEqualTo(incidentId);
        assertThat(found.getActorId()).isEqualTo(7L);
        assertThat(found.getFromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(found.getToStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(found.getReason()).isEqualTo("Datos completos");
        assertThat(found.getCreatedAt()).isEqualTo(Instant.parse("2026-10-28T17:00:00Z"));
    }

    @Test
    void findFirstPageAndAfter_withSeveralChanges_returnNewestFirst() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        StatusChange first = save(incidentId, "2026-10-28T10:00:00Z");
        StatusChange second = save(incidentId, "2026-10-28T11:00:00Z");
        StatusChange third = save(incidentId, "2026-10-28T12:00:00Z");
        save(NEXT_INCIDENT.incrementAndGet(), "2026-10-28T13:00:00Z");

        // when
        List<StatusChange> page = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(2));
        StatusChange last = page.get(1);
        List<StatusChange> next = repository.findByIncidentIdAfter(incidentId, last.getCreatedAt(), last.getId(),
                Limit.of(2));

        // then
        assertThat(page).extracting(StatusChange::getId).containsExactly(third.getId(), second.getId());
        assertThat(next).extracting(StatusChange::getId).containsExactly(first.getId());
    }

    @Test
    void findFirstPageAndAfter_withSameCreatedAt_breakTiesById() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        StatusChange older = save(incidentId, "2026-10-28T10:00:00Z");
        StatusChange newer = save(incidentId, "2026-10-28T10:00:00Z");

        // when
        List<StatusChange> page = repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(1));
        List<StatusChange> next = repository.findByIncidentIdAfter(incidentId, newer.getCreatedAt(), newer.getId(),
                Limit.of(1));

        // then
        assertThat(page).extracting(StatusChange::getId).containsExactly(newer.getId());
        assertThat(next).extracting(StatusChange::getId).containsExactly(older.getId());
    }

    @Test
    void findFirstPage_withMoreChangesThanLimit_appliesLimit() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        save(incidentId, "2026-10-28T10:00:00Z");
        save(incidentId, "2026-10-28T11:00:00Z");
        save(incidentId, "2026-10-28T12:00:00Z");

        // when / then
        assertThat(repository.findByIncidentIdOrderByCreatedAtDescIdDesc(incidentId, Limit.of(2))).hasSize(2);
    }

    @Test
    void findLastBefore_withSeveralChanges_returnsTheLatestBeforeTheInstant() {
        // given (spec lifecycle/003, decisión 3): el último cambio anterior a un comentario
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        save(incidentId, "2026-10-28T10:00:00Z");
        StatusChange beforeComment = save(incidentId, "2026-10-28T11:00:00Z");
        save(incidentId, "2026-10-28T12:00:00Z");

        // when
        var found = repository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
                incidentId, Instant.parse("2026-10-28T11:30:00Z"));

        // then
        assertThat(found).map(StatusChange::getId).contains(beforeComment.getId());
    }

    @Test
    void findLastBefore_withChangeAtTheSameInstant_includesIt() {
        // given (spec 008, decisión 1, que sustituye a la decisión 3 de la spec 003): una solicitud y una respuesta en
        // el mismo instante casan
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        StatusChange sameInstant = save(incidentId, "2026-10-28T11:00:00Z");

        // when / then
        assertThat(repository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
                incidentId, Instant.parse("2026-10-28T11:00:00Z"))).map(StatusChange::getId).contains(sameInstant.getId());
    }

    @Test
    void findLastBefore_withoutChanges_returnsEmpty() {
        // when / then
        assertThat(repository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(
                NEXT_INCIDENT.incrementAndGet(), Instant.parse("2026-10-28T11:00:00Z"))).isEmpty();
    }

    // Los tests de candidatas al cierre automático (spec 006, decisión 4) se deshacen al terminar: sus incidencias no
    // existen, y la tarea de otros tests las veria como candidatas
    @Test
    @Transactional
    void findIncidentIdsWhoseLastChangeIs_resolvedBeforeTheInstant_returnsIt() {
        // given
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        save(incidentId, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-20T10:00:00Z");

        // when
        List<Long> ids = repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));

        // then
        assertThat(ids).contains(incidentId);
    }

    @Test
    @Transactional
    void findIncidentIdsWhoseLastChangeIs_resolvedAtOrAfterTheInstant_skipsIt() {
        // given: el plazo es estricto, como en la spec ("anterior a ahora - N días")
        long atTheInstant = NEXT_INCIDENT.incrementAndGet();
        long after = NEXT_INCIDENT.incrementAndGet();
        save(atTheInstant, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-23T03:00:00Z");
        save(after, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-25T10:00:00Z");

        // when
        List<Long> ids = repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));

        // then
        assertThat(ids).doesNotContain(atTheInstant, after);
    }

    @Test
    @Transactional
    void findIncidentIdsWhoseLastChangeIs_reopenedOrClosedAfterResolving_skipsIt() {
        // given (criterio 3): su último cambio ya no es RESOLVED
        long reopened = NEXT_INCIDENT.incrementAndGet();
        save(reopened, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-10T10:00:00Z");
        save(reopened, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-11T10:00:00Z");
        long closed = NEXT_INCIDENT.incrementAndGet();
        save(closed, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-10T10:00:00Z");
        save(closed, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, "2026-10-11T10:00:00Z");

        // when
        List<Long> ids = repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));

        // then
        assertThat(ids).doesNotContain(reopened, closed);
    }

    @Test
    @Transactional
    void findIncidentIdsWhoseLastChangeIs_resolvedAgainAfterReopening_usesTheLastResolution() {
        // given: reabierta y resuelta otra vez; el plazo cuenta desde la última resolución
        long recent = NEXT_INCIDENT.incrementAndGet();
        save(recent, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-01T10:00:00Z");
        save(recent, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-02T10:00:00Z");
        save(recent, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-28T10:00:00Z");

        // when
        List<Long> ids = repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));

        // then
        assertThat(ids).doesNotContain(recent);
    }

    @Test
    @Transactional
    void findIncidentIdsWhoseLastChangeIs_twoChangesAtTheSameInstant_usesTheHigherId() {
        // given: mismo createdAt; el último es el de id mayor, como en el historial
        long closedLast = NEXT_INCIDENT.incrementAndGet();
        save(closedLast, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-10T10:00:00Z");
        save(closedLast, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, "2026-10-10T10:00:00Z");
        long resolvedLast = NEXT_INCIDENT.incrementAndGet();
        save(resolvedLast, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, "2026-10-10T10:00:00Z");
        save(resolvedLast, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-10T10:00:00Z");

        // when
        List<Long> ids = repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED,
                Instant.parse("2026-10-23T03:00:00Z"));

        // then
        assertThat(ids).contains(resolvedLast).doesNotContain(closedLast);
    }

    @Test
    @Transactional
    void isLastChangeOf_withTheSameCriterionAsTheSelection_answersForOneIncident() {
        // given (revisión de la #124): la comprobación de una sola incidencia dentro de la transacción del cierre
        Instant cutoff = Instant.parse("2026-10-23T03:00:00Z");
        long resolvedLongAgo = NEXT_INCIDENT.incrementAndGet();
        save(resolvedLongAgo, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-20T10:00:00Z");
        long resolvedAgain = NEXT_INCIDENT.incrementAndGet();
        save(resolvedAgain, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-20T10:00:00Z");
        save(resolvedAgain, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-29T10:00:00Z");
        save(resolvedAgain, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-29T10:00:00Z");
        long reopened = NEXT_INCIDENT.incrementAndGet();
        save(reopened, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-20T10:00:00Z");
        save(reopened, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-21T10:00:00Z");

        // when / then: coincide con lo que devuelve la selección para cada una
        assertThat(repository.isLastChangeOf(resolvedLongAgo, IncidentStatus.RESOLVED, cutoff)).isTrue();
        assertThat(repository.isLastChangeOf(resolvedAgain, IncidentStatus.RESOLVED, cutoff)).isFalse();
        assertThat(repository.isLastChangeOf(reopened, IncidentStatus.RESOLVED, cutoff)).isFalse();
        assertThat(repository.isLastChangeOf(NEXT_INCIDENT.incrementAndGet(), IncidentStatus.RESOLVED, cutoff)).isFalse();
        assertThat(repository.findIncidentIdsWhoseLastChangeIs(IncidentStatus.RESOLVED, cutoff))
                .contains(resolvedLongAgo).doesNotContain(resolvedAgain, reopened);
    }

    // Fechas del relleno del panel (spec 013). Cada test empieza el recorrido justo antes de sus incidencias: las de los
    // demás tests tienen ids menores. Se deshacen al terminar, como las candidatas al cierre automático
    @Test
    @Transactional
    void findResolutionDatesAfter_withSeveralIncidents_returnsOneRowEachInOrderWithDatesAndDepartment() {
        // given (criterios 1 y 2): se guardan en desorden; withoutChanges no tiene ningún cambio
        long resolved = NEXT_INCIDENT.incrementAndGet();
        long closed = NEXT_INCIDENT.incrementAndGet();
        long withoutChanges = NEXT_INCIDENT.incrementAndGet();
        long validated = NEXT_INCIDENT.incrementAndGet();
        long rejected = NEXT_INCIDENT.incrementAndGet();
        long reopened = NEXT_INCIDENT.incrementAndGet();
        save(reopened, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        save(reopened, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-02T10:00:00Z");
        save(reopened, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-03T10:00:00Z");
        save(reopened, IncidentStatus.REOPENED, IncidentStatus.ASSIGNED, "2026-10-04T10:00:00Z");
        save(closed, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        save(closed, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-05T10:00:00Z");
        save(closed, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, "2026-10-06T10:00:00Z");
        save(resolved, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        save(resolved, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-07T10:00:00Z");
        save(validated, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, "2026-10-01T09:00:00Z");
        save(rejected, IncidentStatus.VALIDATED, IncidentStatus.REJECTED, "2026-10-01T09:00:00Z");
        assign(resolved, 3L, "2026-10-01T09:00:00Z");
        assign(closed, 4L, "2026-10-01T09:00:00Z");
        assign(reopened, 5L, "2026-10-04T10:00:00Z");

        // when
        List<ResolutionDatesRow> rows = repository.findResolutionDatesAfter(resolved - 1, Limit.of(10));

        // then
        assertThat(rows).containsExactly(
                new ResolutionDatesRow(resolved, Instant.parse("2026-10-07T10:00:00Z"), null, 3L),
                new ResolutionDatesRow(closed, Instant.parse("2026-10-05T10:00:00Z"),
                        Instant.parse("2026-10-06T10:00:00Z"), 4L),
                new ResolutionDatesRow(validated, null, null, null),
                new ResolutionDatesRow(rejected, null, null, null),
                new ResolutionDatesRow(reopened, Instant.parse("2026-10-02T10:00:00Z"), null, 5L));
        assertThat(rows).extracting(ResolutionDatesRow::incidentId).doesNotContain(withoutChanges);
    }

    @Test
    @Transactional
    void findResolutionDatesAfter_resolvedAgainAndClosedByDeadline_returnsTheFirstResolutionAndTheClosing() {
        // given (criterios 4 y 5): reabierta, resuelta otra vez y cerrada por plazo, sin actor (spec 006)
        long incidentId = NEXT_INCIDENT.incrementAndGet();
        save(incidentId, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-02T10:00:00Z");
        save(incidentId, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, "2026-10-03T10:00:00Z");
        save(incidentId, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-08T10:00:00Z");
        repository.save(StatusChange.record(incidentId, null, IncidentStatus.RESOLVED, IncidentStatus.CLOSED,
                "Cierre automático por plazo: 7 días resuelta sin reabrir", Instant.parse("2026-10-16T03:00:00Z")));

        // when
        List<ResolutionDatesRow> rows = repository.findResolutionDatesAfter(incidentId - 1, Limit.of(10));

        // then
        assertThat(rows).containsExactly(new ResolutionDatesRow(incidentId, Instant.parse("2026-10-02T10:00:00Z"),
                Instant.parse("2026-10-16T03:00:00Z"), null));
    }

    @Test
    @Transactional
    void findResolutionDatesAfter_reassignedAndClosed_returnsTheActiveDepartment() {
        // given (criterio 11): asignada a A; reasignada de A a B; asignada a A y cerrada
        long assigned = NEXT_INCIDENT.incrementAndGet();
        long reassigned = NEXT_INCIDENT.incrementAndGet();
        long closed = NEXT_INCIDENT.incrementAndGet();
        save(assigned, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        assign(assigned, 3L, "2026-10-01T09:00:00Z");
        save(reassigned, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        assign(reassigned, 3L, "2026-10-01T09:00:00Z").end(Instant.parse("2026-10-02T09:00:00Z"));
        save(reassigned, IncidentStatus.ASSIGNED, IncidentStatus.ASSIGNED, "2026-10-02T09:00:00Z");
        assignmentRepository.flush();
        assign(reassigned, 4L, "2026-10-02T09:00:00Z");
        save(closed, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        assign(closed, 3L, "2026-10-01T09:00:00Z");
        save(closed, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-05T10:00:00Z");
        save(closed, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, "2026-10-06T10:00:00Z");

        // when
        List<ResolutionDatesRow> rows = repository.findResolutionDatesAfter(assigned - 1, Limit.of(10));

        // then: una fila por incidencia, aunque la reasignada tenga dos asignaciones
        assertThat(rows).extracting(ResolutionDatesRow::incidentId, ResolutionDatesRow::departmentId)
                .containsExactly(tuple(assigned, 3L), tuple(reassigned, 4L), tuple(closed, 3L));
    }

    @Test
    @Transactional
    void findResolutionDatesAfter_withLimit_countsIncidentsNotChangesAndStartsAfterTheGivenId() {
        // given (criterio 3): la primera tiene muchos cambios
        long manyChanges = NEXT_INCIDENT.incrementAndGet();
        long second = NEXT_INCIDENT.incrementAndGet();
        long third = NEXT_INCIDENT.incrementAndGet();
        for (int day = 1; day <= 6; day++) {
            save(manyChanges, IncidentStatus.REPORTED, IncidentStatus.REPORTED, "2026-10-0" + day + "T10:00:00Z");
        }
        save(second, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, "2026-10-01T10:00:00Z");
        save(third, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, "2026-10-01T10:00:00Z");

        // when
        List<ResolutionDatesRow> firstPage = repository.findResolutionDatesAfter(manyChanges - 1, Limit.of(2));
        List<ResolutionDatesRow> afterFirst = repository.findResolutionDatesAfter(manyChanges, Limit.of(2));
        List<ResolutionDatesRow> onlyOne = repository.findResolutionDatesAfter(manyChanges - 1, Limit.of(1));

        // then
        assertThat(firstPage).extracting(ResolutionDatesRow::incidentId).containsExactly(manyChanges, second);
        assertThat(afterFirst).extracting(ResolutionDatesRow::incidentId).containsExactly(second, third);
        assertThat(onlyOne).extracting(ResolutionDatesRow::incidentId).containsExactly(manyChanges);
    }

    @Test
    @Transactional
    void findResolutionDatesAfter_pageInTheMiddle_returnsTheDepartmentOfEachIncidentOfThePage() {
        // given (criterios 3 y 11, plan decisión 5): asignaciones activas antes y después del cursor, y una sin asignar
        // en medio; la página empieza en la segunda
        long before = NEXT_INCIDENT.incrementAndGet();
        long first = NEXT_INCIDENT.incrementAndGet();
        long unassigned = NEXT_INCIDENT.incrementAndGet();
        long reassigned = NEXT_INCIDENT.incrementAndGet();
        save(before, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        assign(before, 3L, "2026-10-01T09:00:00Z");
        save(first, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        save(first, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, "2026-10-03T09:00:00Z");
        assign(first, 4L, "2026-10-01T09:00:00Z");
        save(unassigned, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, "2026-10-01T09:00:00Z");
        save(reassigned, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, "2026-10-01T09:00:00Z");
        assign(reassigned, 4L, "2026-10-01T09:00:00Z").end(Instant.parse("2026-10-02T09:00:00Z"));
        save(reassigned, IncidentStatus.ASSIGNED, IncidentStatus.ASSIGNED, "2026-10-02T09:00:00Z");
        assignmentRepository.flush();
        assign(reassigned, 5L, "2026-10-02T09:00:00Z");

        // when
        List<ResolutionDatesRow> rows = repository.findResolutionDatesAfter(before, Limit.of(10));

        // then: la de antes del cursor no sale, y cada una lleva su departamento activo, no el de otra
        assertThat(rows).containsExactly(
                new ResolutionDatesRow(first, Instant.parse("2026-10-03T09:00:00Z"), null, 4L),
                new ResolutionDatesRow(unassigned, null, null, null),
                new ResolutionDatesRow(reassigned, null, null, 5L));
    }

    private Assignment assign(long incidentId, long departmentId, String startedAt) {
        return assignmentRepository.save(Assignment.start(incidentId, departmentId, 8L, Instant.parse(startedAt)));
    }

    private StatusChange save(long incidentId, IncidentStatus from, IncidentStatus to, String createdAt) {
        return repository.save(StatusChange.record(incidentId, 7L, from, to, null, Instant.parse(createdAt)));
    }

    private StatusChange save(long incidentId, String createdAt) {
        return repository.save(StatusChange.record(incidentId, 7L, IncidentStatus.REPORTED,
                IncidentStatus.REJECTED, "Duplicada", Instant.parse(createdAt)));
    }
}
