package com.urbanpulse.backend.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Historial de cambios de estado contra PostgreSQL real (spec lifecycle/001, criterio 6).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StatusChangeRepositoryIntegrationTest {

    // Sin FK, el id de la incidencia no tiene que existir: cada test usa uno propio para no ver filas de otros
    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(70_000);

    @Autowired
    private StatusChangeRepository repository;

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

    private StatusChange save(long incidentId, IncidentStatus from, IncidentStatus to, String createdAt) {
        return repository.save(StatusChange.record(incidentId, 7L, from, to, null, Instant.parse(createdAt)));
    }

    private StatusChange save(long incidentId, String createdAt) {
        return repository.save(StatusChange.record(incidentId, 7L, IncidentStatus.REPORTED,
                IncidentStatus.REJECTED, "Duplicada", Instant.parse(createdAt)));
    }
}
