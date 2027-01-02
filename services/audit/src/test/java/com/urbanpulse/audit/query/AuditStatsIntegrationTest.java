package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** El registro no se puede borrar: cada test usa sus propios años. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditStatsIntegrationTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private static final List<String> LIFE_CYCLE = List.of("REPORTED", "VALIDATED", "ASSIGNED", "IN_PROGRESS",
            "RESOLVED", "REOPENED", "CLOSED", "REJECTED");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    // Hora de Málaga, que es como se piensan los periodos
    private static Instant madrid(String local) {
        return LocalDateTime.parse(local).atZone(MADRID).toInstant();
    }

    private void ingest(String type, Instant at, UUID incident, String fromStatus, String toStatus) {
        Map<String, Object> data = fromStatus == null ? Map.of()
                : Map.of("fromStatus", fromStatus, "toStatus", toStatus);
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), type, 1, at, incident,
                new AuditEventEnvelope.Actor(1L, "OPERATOR", "Ana"), data));
    }

    private void ingestRelated(String type, Instant at, UUID related) {
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), type, 1, at, UUID.randomUUID(),
                new AuditEventEnvelope.Actor(1L, "OPERATOR", "Ana"),
                Map.of("relatedIncidentUuid", related.toString())));
    }

    private void action(String type, String local) {
        ingest(type, madrid(local), null, null, null);
    }

    // Un alta y su validación: un periodo en REPORTED que va de una a otra
    private void reported(Instant entered, Instant left) {
        UUID incident = UUID.randomUUID();
        ingest("INCIDENT_CREATED", entered, incident, null, null);
        ingest("INCIDENT_VALIDATED", left, incident, "REPORTED", "VALIDATED");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(String route, String from, String to, String groupBy) throws Exception {
        var request = get("/api/v1/audit-stats/" + route)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("AUDITOR"))
                .param("from", from)
                .param("to", to);
        if (groupBy != null) {
            request.param("groupBy", groupBy);
        }
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(body).isEqualTo(200);
        return (List<Map<String, Object>>) jsonMapper.readValue(body, Map.class).get("items");
    }

    private static Map<String, Object> activity(String periodStart, String type, int count) {
        return Map.of("periodStart", periodStart, "type", type, "count", count);
    }

    private static Map<String, Object> reopenedRejected(String periodStart, int reopened, int rejected) {
        return Map.of("periodStart", periodStart, "reopened", reopened, "rejected", rejected);
    }

    private static Map<String, Object> duration(String status, double median, double p90, int sampleSize) {
        return Map.of("status", status, "medianHours", median, "p90Hours", p90, "sampleSize", sampleSize);
    }

    @Test
    void activityIsCountedByTypeAndByDayOrWeek() throws Exception {
        action("B_TYPE", "2029-03-06T10:00:00");
        action("A_TYPE", "2029-03-06T11:00:00");
        action("A_TYPE", "2029-03-06T12:00:00");
        action("A_TYPE", "2029-03-08T12:00:00");

        assertThat(items("activity", "2029-03-01", "2029-03-31", null)).containsExactly(
                activity("2029-03-06", "A_TYPE", 2),
                activity("2029-03-06", "B_TYPE", 1),
                activity("2029-03-08", "A_TYPE", 1));
        assertThat(items("activity", "2029-03-01", "2029-03-31", "WEEK")).containsExactly(
                activity("2029-03-05", "A_TYPE", 3),
                activity("2029-03-05", "B_TYPE", 1));
    }

    @Test
    void aWeekCutByThePeriodOnlyCountsTheRequestedDays() throws Exception {
        for (String day : List.of("2030-12-30", "2030-12-31", "2031-01-02", "2031-01-05", "2031-01-06",
                "2031-01-08")) {
            action("INCIDENT_REJECTED", day + "T12:00:00");
        }

        assertThat(items("activity", "2030-12-31", "2031-01-07", "WEEK")).containsExactly(
                activity("2030-12-30", "INCIDENT_REJECTED", 3),
                activity("2031-01-06", "INCIDENT_REJECTED", 1));
        assertThat(items("reopened-rejected", "2030-12-31", "2031-01-07", "WEEK")).containsExactly(
                reopenedRejected("2030-12-30", 0, 3),
                reopenedRejected("2031-01-06", 0, 1));
    }

    @Test
    void anActionJustAfterMidnightInMadridCountsOnThatDay() throws Exception {
        action("LATE", "2033-07-10T00:30:00");
        action("LATE", "2033-01-10T00:30:00");

        assertThat(items("activity", "2033-07-10", "2033-07-10", null))
                .containsExactly(activity("2033-07-10", "LATE", 1));
        assertThat(items("activity", "2033-01-10", "2033-01-10", null))
                .containsExactly(activity("2033-01-10", "LATE", 1));
        assertThat(items("activity", "2033-07-09", "2033-07-09", null)).isEmpty();
        assertThat(items("activity", "2033-01-09", "2033-01-09", null)).isEmpty();
    }

    @Test
    void theDaysTheClockChangesCountWholeAndPeriodsLastTheRealTime() throws Exception {
        for (String day : List.of("2027-03-28", "2027-10-31")) {
            action("CLOCK", day + "T00:30:00");
            action("CLOCK", day + "T23:30:00");
        }
        reported(madrid("2027-03-27T12:00:00"), madrid("2027-03-28T12:00:00"));
        reported(madrid("2027-10-30T12:00:00"), madrid("2027-10-31T12:00:00"));

        assertThat(items("activity", "2027-03-28", "2027-03-28", null))
                .contains(activity("2027-03-28", "CLOCK", 2));
        assertThat(items("activity", "2027-10-31", "2027-10-31", null))
                .contains(activity("2027-10-31", "CLOCK", 2));
        assertThat(items("state-durations", "2027-03-28", "2027-03-28", null))
                .containsExactly(duration("REPORTED", 23, 23, 1));
        assertThat(items("state-durations", "2027-10-31", "2027-10-31", null))
                .containsExactly(duration("REPORTED", 25, 25, 1));
    }

    @Test
    void stateDurationsFollowTheLifeCycleAndUnknownStatesGoLastAlphabetically() throws Exception {
        Instant start = madrid("2045-09-01T00:00:00");
        for (String status : List.of("ZOMBIE", "CLOSED", "IN_PROGRESS", "REJECTED", "REPORTED", "ARCHIVED",
                "REOPENED", "ASSIGNED", "RESOLVED", "VALIDATED")) {
            UUID incident = UUID.randomUUID();
            // Entra en el estado y sale de él: un único periodo terminado
            ingest("INCIDENT_STATUS_SET", start, incident, "NONE", status);
            ingest("INCIDENT_STATUS_SET", start.plus(1, ChronoUnit.HOURS), incident, status, "NONE");
        }

        assertThat(items("state-durations", "2045-09-01", "2045-09-30", null))
                .extracting(item -> item.get("status"))
                .containsExactly("REPORTED", "VALIDATED", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "REOPENED",
                        "CLOSED", "REJECTED", "ARCHIVED", "ZOMBIE");
    }

    @Test
    void medianAndP90AreTheOnesCalculatedByHandInLifeCycleOrder() throws Exception {
        Instant start = madrid("2034-02-01T00:00:00");
        for (int hours : new int[] {10, 1, 4, 2, 3}) {
            reported(start, start.plus(hours, ChronoUnit.HOURS));
        }
        for (int hours : new int[] {1, 2}) {
            UUID incident = UUID.randomUUID();
            ingest("INCIDENT_ASSIGNED", start, incident, "VALIDATED", "ASSIGNED");
            ingest("INCIDENT_STARTED", start.plus(hours, ChronoUnit.HOURS), incident, "ASSIGNED", "IN_PROGRESS");
        }

        List<Map<String, Object>> items = items("state-durations", "2034-02-01", "2034-02-28", null);

        assertThat(items).extracting(item -> item.get("status")).containsExactly("REPORTED", "ASSIGNED");
        // p90 entre el cuarto y el quinto valor: 4 + 0,6 * (10 - 4)
        assertDuration(items.get(0), 3, 7.6, 5);
        assertDuration(items.get(1), 1.5, 1.9, 2);
    }

    private static void assertDuration(Map<String, Object> item, double median, double p90, int sampleSize) {
        assertThat(((Number) item.get("medianHours")).doubleValue()).isCloseTo(median, within(1e-9));
        assertThat(((Number) item.get("p90Hours")).doubleValue()).isCloseTo(p90, within(1e-9));
        assertThat(item.get("sampleSize")).isEqualTo(sampleSize);
    }

    @Test
    void aPeriodCountsIfItEndsInsideTheIntervalEvenIfItStartedBefore() throws Exception {
        Instant start = madrid("2035-05-10T00:00:00");
        Instant end = madrid("2035-05-12T00:00:00");
        // La duración en horas identifica cada periodo
        for (var period : Map.of(start, 100, end.minus(1, ChronoUnit.MICROS), 200).entrySet()) {
            reported(period.getKey().minus(period.getValue(), ChronoUnit.HOURS), period.getKey());
        }
        reported(start.minus(1, ChronoUnit.MICROS).minus(1, ChronoUnit.HOURS), start.minus(1, ChronoUnit.MICROS));
        reported(end.minus(1, ChronoUnit.HOURS), end);

        assertThat(items("state-durations", "2035-05-10", "2035-05-11", null))
                .containsExactly(duration("REPORTED", 150, 190, 2));
    }

    @Test
    void anUnfinishedPeriodDoesNotCount() throws Exception {
        UUID incident = UUID.randomUUID();
        ingest("INCIDENT_CREATED", madrid("2036-04-01T10:00:00"), incident, null, null);
        ingest("INCIDENT_VALIDATED", madrid("2036-04-01T12:00:00"), incident, "REPORTED", "VALIDATED");

        assertThat(items("state-durations", "2036-04-01", "2036-04-30", null))
                .containsExactly(duration("REPORTED", 2, 2, 1));
    }

    @Test
    void thePeriodCutByAMergeDoesNotCountButTheOnesBeforeDo() throws Exception {
        Instant start = madrid("2041-04-01T00:00:00");
        for (int hours : new int[] {10, 20}) {
            UUID incident = UUID.randomUUID();
            ingest("INCIDENT_VALIDATED", start, incident, "REPORTED", "VALIDATED");
            ingest("INCIDENT_ASSIGNED", start.plus(hours, ChronoUnit.HOURS), incident, "VALIDATED", "ASSIGNED");
        }
        UUID absorbed = UUID.randomUUID();
        ingest("INCIDENT_CREATED", start, absorbed, null, null);
        ingest("INCIDENT_VALIDATED", start.plus(2, ChronoUnit.HOURS), absorbed, "REPORTED", "VALIDATED");
        ingestRelated("INCIDENT_MERGED", start.plus(3, ChronoUnit.HOURS), absorbed);

        List<Map<String, Object>> items = items("state-durations", "2041-04-01", "2041-04-30", null);

        assertThat(items).extracting(item -> item.get("status")).containsExactly("REPORTED", "VALIDATED");
        assertDuration(items.get(0), 2, 2, 1);
        assertDuration(items.get(1), 15, 19, 2);
    }

    @Test
    void theIncidentThatComesFromASplitCountsFromTheSplit() throws Exception {
        Instant split = madrid("2042-04-01T00:00:00");
        UUID separated = UUID.randomUUID();
        ingestRelated("INCIDENT_SPLIT", split, separated);
        ingest("INCIDENT_VALIDATED", split.plus(3, ChronoUnit.HOURS), separated, "REPORTED", "VALIDATED");

        assertThat(items("state-durations", "2042-04-01", "2042-04-30", null))
                .containsExactly(duration("REPORTED", 3, 3, 1));
    }

    @Test
    void mergingAndSplittingCountAsOneActionEach() throws Exception {
        ingestRelated("INCIDENT_MERGED", madrid("2043-04-01T10:00:00"), UUID.randomUUID());
        ingestRelated("INCIDENT_SPLIT", madrid("2043-04-01T11:00:00"), UUID.randomUUID());

        assertThat(items("activity", "2043-04-01", "2043-04-30", null)).containsExactly(
                activity("2043-04-01", "INCIDENT_MERGED", 1), activity("2043-04-01", "INCIDENT_SPLIT", 1));
        assertThat(items("staff-activity", "2043-04-01", "2043-04-30", null)).singleElement()
                .satisfies(person -> assertThat(person).containsEntry("actorId", 1).containsEntry("count", 2));
    }

    @Test
    void twoReopeningsOfTheSameIncidentCountTwo() throws Exception {
        UUID incident = UUID.randomUUID();
        ingest("INCIDENT_REOPENED", madrid("2037-06-01T10:00:00"), incident, "RESOLVED", "REOPENED");
        ingest("INCIDENT_REOPENED", madrid("2037-06-01T18:00:00"), incident, "RESOLVED", "REOPENED");
        action("INCIDENT_REJECTED", "2037-06-03T10:00:00");
        action("INCIDENT_CREATED", "2037-06-04T10:00:00");

        assertThat(items("reopened-rejected", "2037-06-01", "2037-06-30", null)).containsExactly(
                reopenedRejected("2037-06-01", 2, 0),
                reopenedRejected("2037-06-03", 0, 1));
        assertThat(items("reopened-rejected", "2037-06-01", "2037-06-30", "WEEK"))
                .containsExactly(reopenedRejected("2037-06-01", 2, 1));
    }

    @Test
    void withoutDataTheListIsEmptyAlsoAtTheExtremeDatesAccepted() throws Exception {
        for (String day : List.of("0001-01-01", "2098-01-01", "9999-12-31")) {
            for (String route : List.of("activity", "reopened-rejected", "state-durations")) {
                assertThat(items(route, day, day, null)).as("%s %s", route, day).isEmpty();
            }
        }
    }

    @Test
    void theThreeFiguresMatchTheOnesCalculatedFromTheLog() throws Exception {
        // Varias incidencias con sus cambios repartidos por semanas, algunas en horas que en UTC son otro día
        Instant base = madrid("2040-03-19T00:10:00");
        for (int i = 0; i < 12; i++) {
            UUID incident = UUID.randomUUID();
            Instant at = base.plus(i * 31L, ChronoUnit.HOURS);
            ingest("INCIDENT_CREATED", at, incident, null, null);
            ingest("INCIDENT_VALIDATED", at.plus(i + 1L, ChronoUnit.HOURS), incident, "REPORTED", "VALIDATED");
            ingest("INCIDENT_PRIORITY_CHANGED", at.plus(20, ChronoUnit.HOURS), incident, null, null);
            ingest("INCIDENT_ASSIGNED", at.plus(3L * i + 24, ChronoUnit.HOURS), incident, "VALIDATED", "ASSIGNED");
            if (i % 3 == 0) {
                ingest("INCIDENT_REJECTED", at.plus(200, ChronoUnit.HOURS), incident, "ASSIGNED", "REJECTED");
            }
            if (i % 4 == 0) {
                ingest("INCIDENT_REOPENED", at.plus(300, ChronoUnit.HOURS), incident, "REJECTED", "REOPENED");
            }
        }
        String from = "2040-03-21";
        String to = "2040-04-04";

        for (String groupBy : List.of("DAY", "WEEK")) {
            // isodow: lunes 1; restando se llega al lunes de la semana
            String period = groupBy.equals("DAY") ? "day" : "day - (cast(extract(isodow from day) as int) - 1)";
            String events = "(select cast(occurred_at at time zone 'Europe/Madrid' as date) as day, type "
                    + "from audit_events) e where day between cast(:from as date) and cast(:to as date)";

            assertThat(items("activity", from, to, groupBy)).isNotEmpty().containsExactlyElementsOf(jdbc
                    .sql("select " + period + " as p, type, count(*) as n from " + events + " group by 1, 2 order by 1, 2")
                    .param("from", from).param("to", to)
                    .query((row, n) -> activity(row.getString("p"), row.getString("type"), row.getInt("n")))
                    .list());
            assertThat(items("reopened-rejected", from, to, groupBy)).isNotEmpty().containsExactlyElementsOf(jdbc
                    .sql("select " + period + " as p, "
                            + "count(*) filter (where type = 'INCIDENT_REOPENED') as reopened, "
                            + "count(*) filter (where type = 'INCIDENT_REJECTED') as rejected from " + events
                            + " and type in ('INCIDENT_REOPENED', 'INCIDENT_REJECTED') group by 1 order by 1")
                    .param("from", from).param("to", to)
                    .query((row, n) -> reopenedRejected(row.getString("p"), row.getInt("reopened"),
                            row.getInt("rejected")))
                    .list());
        }

        Map<String, List<Double>> hours = new TreeMap<>();
        // El siguiente cambio de cada incidencia, sin funciones de ventana
        jdbc.sql("""
                with changes as (select * from audit_events
                    where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status))
                select coalesce(a.to_status, 'REPORTED') as status,
                    extract(epoch from b.occurred_at - a.occurred_at) / 3600 as hours
                from changes a
                join lateral (select * from changes n
                    where n.incident_uuid = a.incident_uuid and (n.occurred_at, n.event_id) > (a.occurred_at, a.event_id)
                    order by n.occurred_at, n.event_id limit 1) b on b.from_status = coalesce(a.to_status, 'REPORTED')
                where cast(b.occurred_at at time zone 'Europe/Madrid' as date)
                    between cast(:from as date) and cast(:to as date)
                """)
                .param("from", from).param("to", to)
                .query(row -> {
                    hours.computeIfAbsent(row.getString("status"), status -> new ArrayList<>())
                            .add(row.getDouble("hours"));
                });

        List<Map<String, Object>> items = items("state-durations", from, to, null);
        assertThat(items).isNotEmpty().extracting(item -> item.get("status"))
                .containsExactlyElementsOf(hours.keySet().stream()
                        .sorted(Comparator.comparingInt(LIFE_CYCLE::indexOf))
                        .toList());
        for (Map<String, Object> item : items) {
            List<Double> sorted = hours.get((String) item.get("status")).stream().sorted().toList();
            assertDuration(item, percentile(sorted, 0.5), percentile(sorted, 0.9), sorted.size());
        }
    }

    private static double percentile(List<Double> sorted, double fraction) {
        double position = fraction * (sorted.size() - 1);
        int below = (int) position;
        int above = Math.min(below + 1, sorted.size() - 1);
        return sorted.get(below) + (position - below) * (sorted.get(above) - sorted.get(below));
    }
}
