package com.urbanpulse.audit.summary;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

// El registro no se puede borrar: cada test usa sus propias incidencias
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentStatePeriodsIntegrationTest {

    @Autowired
    AuditEventIngestion ingestion;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    record Period(String status, Instant enteredAt, Instant leftAt, boolean endedByMerge) {
    }

    private static Instant at(int hour) {
        return Instant.parse("2032-01-10T00:00:00Z").plus(Duration.ofHours(hour));
    }

    private static Period period(String status, int from, int to) {
        return new Period(status, at(from), at(to), false);
    }

    private static Period periodEndedByMerge(String status, int from, int to) {
        return new Period(status, at(from), at(to), true);
    }

    private static AuditEventEnvelope event(
            UUID eventId, UUID incident, String type, Instant occurredAt, Map<String, Object> data) {
        return new AuditEventEnvelope(eventId, type, 1, occurredAt, incident, null, data);
    }

    private static AuditEventEnvelope created(UUID incident, Instant occurredAt) {
        return event(UUID.randomUUID(), incident, "INCIDENT_CREATED", occurredAt, Map.of());
    }

    private static AuditEventEnvelope change(UUID incident, Instant occurredAt, String from, String to) {
        return change(UUID.randomUUID(), incident, occurredAt, from, to);
    }

    private static AuditEventEnvelope change(
            UUID eventId, UUID incident, Instant occurredAt, String from, String to) {
        return event(eventId, incident, "INCIDENT_STATUS_CHANGED", occurredAt,
                Map.of("fromStatus", from, "toStatus", to));
    }

    private static AuditEventEnvelope related(UUID incident, String type, Instant occurredAt, UUID related) {
        return event(UUID.randomUUID(), incident, type, occurredAt, Map.of("relatedIncidentUuid", related.toString()));
    }

    private void ingestAll(List<AuditEventEnvelope> events) {
        events.forEach(ingestion::ingest);
    }

    private List<Period> periods(UUID incident) {
        return jdbc.sql("""
                select status, entered_at, left_at, ended_by_merge from incident_state_periods
                where incident_uuid = :incident order by entered_at
                """)
                .param("incident", incident)
                .query((rs, row) -> new Period(rs.getString("status"),
                        rs.getObject("entered_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("left_at", OffsetDateTime.class).toInstant(),
                        rs.getBoolean("ended_by_merge")))
                .list();
    }

    @Test
    @DisplayName("Un ciclo completo deja un periodo por estado terminado; el último estado no tiene")
    void fullCycle() {
        UUID incident = UUID.randomUUID();

        ingestAll(List.of(
                created(incident, at(0)),
                change(incident, at(1), "REPORTED", "VALIDATED"),
                change(incident, at(2), "VALIDATED", "ASSIGNED"),
                change(incident, at(3), "ASSIGNED", "IN_PROGRESS"),
                event(UUID.randomUUID(), incident, "INCIDENT_ASSIGNED", at(4),
                        Map.of("fromStatus", "IN_PROGRESS", "toStatus", "ASSIGNED")),
                change(incident, at(5), "ASSIGNED", "IN_PROGRESS"),
                change(incident, at(6), "IN_PROGRESS", "RESOLVED"),
                change(incident, at(7), "RESOLVED", "REOPENED"),
                change(incident, at(8), "REOPENED", "ASSIGNED")));

        assertThat(periods(incident)).containsExactly(
                period("REPORTED", 0, 1),
                period("VALIDATED", 1, 2),
                period("ASSIGNED", 2, 3),
                period("IN_PROGRESS", 3, 4),
                period("ASSIGNED", 4, 5),
                period("IN_PROGRESS", 5, 6),
                period("RESOLVED", 6, 7),
                period("REOPENED", 7, 8));
    }

    @Test
    @DisplayName("Solo con el alta no hay periodos; al validar aparece el de REPORTED")
    void createdOnly() {
        UUID incident = UUID.randomUUID();

        ingestion.ingest(created(incident, at(0)));
        assertThat(periods(incident)).isEmpty();

        ingestion.ingest(change(incident, at(1), "REPORTED", "VALIDATED"));
        assertThat(periods(incident)).containsExactly(period("REPORTED", 0, 1));
    }

    @Test
    @DisplayName("Los eventos que no cambian el estado no cortan ningún periodo")
    void eventsWithoutStatusChangeDoNotCut() {
        UUID incident = UUID.randomUUID();

        ingestAll(List.of(
                created(incident, at(0)),
                event(UUID.randomUUID(), incident, "INCIDENT_INFO_REQUESTED", at(1), Map.of()),
                event(UUID.randomUUID(), incident, "INCIDENT_PRIORITY_CHANGED", at(2), Map.of()),
                change(incident, at(3), "REPORTED", "VALIDATED"),
                event(UUID.randomUUID(), incident, "INCIDENT_ASSIGNED", at(4), Map.of()),
                change(incident, at(5), "VALIDATED", "VALIDATED"),
                change(incident, at(6), "VALIDATED", "ASSIGNED")));

        assertThat(periods(incident)).containsExactly(period("REPORTED", 0, 3), period("VALIDATED", 3, 6));
    }

    @Test
    @DisplayName("El orden de llegada no cambia los periodos")
    void arrivalOrderDoesNotMatter() {
        for (List<Integer> order : permutations(List.of(0, 1, 2, 3))) {
            UUID incident = UUID.randomUUID();
            List<AuditEventEnvelope> events = List.of(
                    created(incident, at(0)),
                    change(incident, at(1), "REPORTED", "VALIDATED"),
                    change(incident, at(2), "VALIDATED", "ASSIGNED"),
                    change(incident, at(3), "ASSIGNED", "IN_PROGRESS"));

            order.forEach(i -> ingestion.ingest(events.get(i)));

            assertThat(periods(incident)).as("orden %s", order).containsExactly(
                    period("REPORTED", 0, 1), period("VALIDATED", 1, 2), period("ASSIGNED", 2, 3));
        }
    }

    private static List<List<Integer>> permutations(List<Integer> items) {
        if (items.isEmpty()) {
            return List.of(List.of());
        }
        List<List<Integer>> result = new ArrayList<>();
        for (Integer first : items) {
            List<Integer> rest = items.stream().filter(item -> !item.equals(first)).toList();
            for (List<Integer> tail : permutations(rest)) {
                List<Integer> permutation = new ArrayList<>(List.of(first));
                permutation.addAll(tail);
                result.add(permutation);
            }
        }
        return result;
    }

    @Test
    @DisplayName("Mientras falta un cambio no se inventan sus periodos; cuando llega, quedan todos")
    void missingChangeLeavesGap() {
        UUID incident = UUID.randomUUID();

        ingestAll(List.of(
                created(incident, at(0)),
                change(incident, at(1), "REPORTED", "VALIDATED"),
                change(incident, at(3), "ASSIGNED", "IN_PROGRESS"),
                change(incident, at(4), "IN_PROGRESS", "RESOLVED")));
        assertThat(periods(incident)).containsExactly(period("REPORTED", 0, 1), period("IN_PROGRESS", 3, 4));

        ingestion.ingest(change(incident, at(2), "VALIDATED", "ASSIGNED"));
        assertThat(periods(incident)).containsExactly(
                period("REPORTED", 0, 1),
                period("VALIDATED", 1, 2),
                period("ASSIGNED", 2, 3),
                period("IN_PROGRESS", 3, 4));
    }

    @Test
    @DisplayName("Sin el alta, el primer periodo es el que abre el primer cambio conocido")
    void withoutCreatedEvent() {
        UUID incident = UUID.randomUUID();

        ingestAll(List.of(
                change(incident, at(1), "REPORTED", "VALIDATED"),
                change(incident, at(2), "VALIDATED", "ASSIGNED")));

        assertThat(periods(incident)).containsExactly(period("VALIDATED", 1, 2));
    }

    @Test
    @DisplayName("Dos cambios con la misma fecha se ordenan igual lleguen como lleguen")
    void sameInstantIsOrderedByEventId() {
        assertThat(periodsWithTie(false)).containsExactlyInAnyOrder(
                period("REPORTED", 0, 1), period("VALIDATED", 1, 1), period("ASSIGNED", 1, 2));
        assertThat(periodsWithTie(true)).containsExactlyInAnyOrder(
                period("REPORTED", 0, 1), period("VALIDATED", 1, 1), period("ASSIGNED", 1, 2));
    }

    private List<Period> periodsWithTie(boolean reversed) {
        UUID incident = UUID.randomUUID();
        long random = ThreadLocalRandom.current().nextLong();
        List<AuditEventEnvelope> tie = new ArrayList<>(List.of(
                change(new UUID(1, random), incident, at(1), "REPORTED", "VALIDATED"),
                change(new UUID(2, random), incident, at(1), "VALIDATED", "ASSIGNED")));
        if (reversed) {
            Collections.reverse(tie);
        }

        ingestion.ingest(created(incident, at(0)));
        ingestAll(tie);
        ingestion.ingest(change(incident, at(2), "ASSIGNED", "IN_PROGRESS"));
        return periods(incident);
    }

    @Test
    @DisplayName("Un periodo que cruza el cambio de hora dura las horas reales")
    void periodAcrossDaylightSavingChange() {
        UUID incident = UUID.randomUUID();

        ingestAll(List.of(
                created(incident, Instant.parse("2026-10-24T22:30:00Z")),
                change(incident, Instant.parse("2026-10-25T22:30:00Z"), "REPORTED", "VALIDATED")));

        assertThat(periods(incident)).singleElement()
                .satisfies(p -> assertThat(Duration.between(p.enteredAt(), p.leftAt()))
                        .isEqualTo(Duration.ofHours(24)));
    }

    @Test
    @DisplayName("Dos eventos a la vez de la misma incidencia no se pisan los periodos")
    void concurrentEventsOfSameIncident() throws Exception {
        UUID incident = UUID.randomUUID();
        ingestion.ingest(created(incident, at(0)));
        AuditEventEnvelope first = change(incident, at(1), "REPORTED", "VALIDATED");
        // Otro tipo y sin actor: no comparte contadores, solo puede esperar por la incidencia
        AuditEventEnvelope second = event(UUID.randomUUID(), incident, "INCIDENT_ASSIGNED", at(2),
                Map.of("fromStatus", "VALIDATED", "toStatus", "ASSIGNED"));

        ingestAtTheSameTime(first, second);

        assertThat(periods(incident)).containsExactly(period("REPORTED", 0, 1), period("VALIDATED", 1, 2));
    }

    // El segundo llega mientras el primero no ha terminado, y tiene que esperar por la incidencia
    private void ingestAtTheSameTime(AuditEventEnvelope first, AuditEventEnvelope second) throws Exception {
        AtomicReference<Future<Boolean>> other = new AtomicReference<>();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            transaction.executeWithoutResult(status -> {
                ingestion.ingest(first);
                other.set(executor.submit(() -> ingestion.ingest(second)));
                awaitWaitingAdvisoryLock();
            });
            assertThat(other.get().get(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }

    private void awaitWaitingAdvisoryLock() {
        Instant deadline = Instant.now().plusSeconds(10);
        while (waitingAdvisoryLocks() == 0) {
            assertThat(Instant.now()).as("nadie espera el bloqueo de la incidencia").isBefore(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private int waitingAdvisoryLocks() {
        return jdbc.sql("select count(*) from pg_locks where locktype = 'advisory' and not granted")
                .query(Integer.class).single();
    }

    @Test
    @DisplayName("Un evento repetido no cambia los periodos")
    void repeatedEventDoesNotChangePeriods() {
        UUID incident = UUID.randomUUID();
        AuditEventEnvelope validated = change(incident, at(1), "REPORTED", "VALIDATED");
        ingestAll(List.of(created(incident, at(0)), validated));

        assertThat(ingestion.ingest(validated)).isFalse();

        assertThat(periods(incident)).containsExactly(period("REPORTED", 0, 1));
    }

    @Test
    @DisplayName("Unir corta el periodo de la absorbida y separar abre el de la nueva, lleguen como lleguen y repetidos")
    void mergeAndSplitInAnyOrder() {
        for (List<Integer> order : permutations(List.of(0, 1, 2, 3, 4))) {
            UUID survivor = UUID.randomUUID();
            UUID absorbed = UUID.randomUUID();
            UUID separated = UUID.randomUUID();
            List<AuditEventEnvelope> events = List.of(
                    created(absorbed, at(1)),
                    change(absorbed, at(2), "REPORTED", "VALIDATED"),
                    related(survivor, "INCIDENT_MERGED", at(5), absorbed),
                    related(survivor, "INCIDENT_SPLIT", at(6), separated),
                    change(separated, at(9), "REPORTED", "VALIDATED"));

            order.forEach(i -> ingestion.ingest(events.get(i)));
            order.forEach(i -> ingestion.ingest(events.get(i)));

            assertThat(periods(absorbed)).as("orden %s", order)
                    .containsExactly(period("REPORTED", 1, 2), periodEndedByMerge("VALIDATED", 2, 5));
            assertThat(periods(separated)).as("orden %s", order).containsExactly(period("REPORTED", 6, 9));
            assertThat(periods(survivor)).as("orden %s", order).isEmpty();
        }
    }

    @Test
    @DisplayName("Una incidencia absorbida sin validar termina su periodo en REPORTED")
    void mergeOfReportedIncident() {
        UUID absorbed = UUID.randomUUID();

        ingestAll(List.of(created(absorbed, at(0)), related(UUID.randomUUID(), "INCIDENT_MERGED", at(3), absorbed)));

        assertThat(periods(absorbed)).containsExactly(periodEndedByMerge("REPORTED", 0, 3));
    }

    @Test
    @DisplayName("Unir y separar no cortan los periodos de la que sigue ni los de la de origen")
    void mergeAndSplitDoNotCutTheOtherIncident() {
        UUID survivor = UUID.randomUUID();

        ingestAll(List.of(
                created(survivor, at(0)),
                related(survivor, "INCIDENT_MERGED", at(1), UUID.randomUUID()),
                related(survivor, "INCIDENT_SPLIT", at(2), UUID.randomUUID()),
                change(survivor, at(3), "REPORTED", "VALIDATED")));

        assertThat(periods(survivor)).containsExactly(period("REPORTED", 0, 3));
    }

    @Test
    @DisplayName("Una unión y una separación del formato anterior no crean ni cortan periodos")
    void mergeAndSplitInThePreviousFormat() {
        UUID survivor = UUID.randomUUID();
        UUID absorbed = UUID.randomUUID();
        UUID separated = UUID.randomUUID();

        ingestAll(List.of(
                created(survivor, at(0)),
                created(absorbed, at(0)),
                event(UUID.randomUUID(), survivor, "INCIDENT_MERGED", at(1),
                        Map.of("detail", "absorbedUuid=" + absorbed)),
                event(UUID.randomUUID(), survivor, "INCIDENT_SPLIT", at(2), Map.of("detail", "newUuid=" + separated)),
                change(separated, at(3), "REPORTED", "VALIDATED"),
                change(survivor, at(4), "REPORTED", "VALIDATED")));

        assertThat(periods(survivor)).containsExactly(period("REPORTED", 0, 4));
        assertThat(periods(absorbed)).isEmpty();
        assertThat(periods(separated)).isEmpty();
    }

    @Test
    @DisplayName("La unión y un cambio de la absorbida a la vez no se pisan los periodos")
    void concurrentMergeAndChangeOfAbsorbedIncident() throws Exception {
        UUID absorbed = UUID.randomUUID();
        ingestion.ingest(created(absorbed, at(0)));

        ingestAtTheSameTime(change(absorbed, at(1), "REPORTED", "VALIDATED"),
                related(UUID.randomUUID(), "INCIDENT_MERGED", at(2), absorbed));

        assertThat(periods(absorbed))
                .containsExactly(period("REPORTED", 0, 1), periodEndedByMerge("VALIDATED", 1, 2));
    }
}
