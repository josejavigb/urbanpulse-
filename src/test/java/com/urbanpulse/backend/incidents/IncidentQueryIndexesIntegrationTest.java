package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.Comment;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Las consultas C1 a C5 de incidencias devuelven las mismas filas en el mismo orden antes y después de la migración
 * de índices (spec incidents/014, criterio 3). Los ids de cada consulta se guardan en
 * {@code src/test/resources/incidents/query-results-baseline.json}, generado con el código anterior a la migración
 * sobre las 1.000 incidencias de la carga por SQL (spec incidents/010, semilla 42). Si el cambio es intencionado,
 * regenera la línea base con {@code ./mvnw -Dtest=IncidentQueryIndexesIntegrationTest -DupdateSnapshot=true test}.
 * <p>
 * Los parámetros (categoría, ciudadano, cajas, cursores) salen de la propia carga con SQL determinista, para que cada
 * consulta devuelva filas. Tiene su propia base en el contenedor de {@link VolumeDataIntegrationTest}, porque la carga
 * se hace antes de que arranque la aplicación.
 */
@SpringBootTest
class IncidentQueryIndexesIntegrationTest {

    static final String DB = "query_indexes";
    static final Path BASELINE = Path.of("src", "test", "resources", "incidents", "query-results-baseline.json");
    static final String REGENERATE =
            "./mvnw -Dtest=IncidentQueryIndexesIntegrationTest -DupdateSnapshot=true test";

    static final Instant REFERENCE = Instant.parse(VolumeDataIntegrationTest.REFERENCE_DATE + "T00:00:00Z");
    static final Set<IncidentStatus> STAFF_DEFAULT = EnumSet.of(
            IncidentStatus.REPORTED, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED);
    static final Set<IncidentStatus> OPEN = EnumSet.of(IncidentStatus.REPORTED, IncidentStatus.VALIDATED,
            IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, IncidentStatus.REOPENED);
    // Las cajas de lib/queries.mjs: la del centro (lo que ve un móvil ampliado) y la de todos los distritos
    static final GeoBoundingBox CENTER_BOX = new GeoBoundingBox(36.7113, 36.7313, -4.4344, -4.4084);
    static final GeoBoundingBox CITY_BOX = new GeoBoundingBox(36.6, 36.8, -4.6, -4.3);
    static final int PAGE = 20;
    static final int SEEDED_ROWS = 45;
    static final long C5_INCIDENT = 1L;
    static final double METERS_PER_DEGREE = 111_320;

    @Autowired
    IncidentRepository incidents;

    @Autowired
    AttachmentRepository attachments;

    @Autowired
    CommentRepository comments;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeAll
    static void generateData() throws Exception {
        VolumeDataIntegrationTest.POSTGRES.start();
        VolumeDataIntegrationTest.generate(DB, VolumeDataIntegrationTest.SIZE, VolumeDataIntegrationTest.SEED);
        seedAttachmentsAndComments(VolumeDataIntegrationTest.jdbcFor(DB));
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> VolumeDataIntegrationTest.jdbcUrl(DB));
        registry.add("spring.datasource.username", VolumeDataIntegrationTest.POSTGRES::getUsername);
        registry.add("spring.datasource.password", VolumeDataIntegrationTest.POSTGRES::getPassword);
    }

    @Test
    void queries_afterMigration_returnSameRowsInSameOrderAsBaseline() throws IOException {
        // given / when
        Map<String, List<Long>> actual = runQueries();

        // then
        if (Boolean.getBoolean("updateSnapshot")) {
            write(actual);
            return;
        }
        if (Files.notExists(BASELINE)) {
            fail("No existe " + BASELINE + ". Genérala con: " + REGENERATE);
        }
        Map<String, List<Long>> baseline = read();
        assertThat(actual.keySet()).as("Las consultas de la línea base").containsExactlyElementsOf(baseline.keySet());
        baseline.forEach((query, expected) -> assertThat(actual.get(query))
                .as("%s: los ids, en orden, ya no coinciden con la línea base. Si el cambio es intencionado, "
                        + "regenera con: %s", query, REGENERATE)
                .containsExactlyElementsOf(expected));
    }

    @Test
    void migration_createsTheApprovedIndexesAndNotTheDiscardedOnes() {
        // given / when
        List<String> indexes = jdbc.queryForList(
                "select indexname from pg_indexes where schemaname = 'public' and tablename = 'incidents' "
                        + "order by indexname", String.class);

        // then: los tres aprobados (resultados/decision.md) y ninguno de los descartados. No se compara el conjunto
        // exacto porque otras specs de incidents añaden sus propios índices (p. ej. el uuid de la spec 015)
        assertThat(indexes).contains("incidents_priority_rank_created_idx",
                "incidents_open_priority_rank_created_idx", "incidents_open_location_idx");
        assertThat(indexes).doesNotContain("incidents_created_idx", "incidents_lat_lon_idx");
    }

    @Test
    void priorityRank_isGeneratedAndNotWritten() {
        // given: una incidencia nueva, sin prioridad. Se borra al acabar para no cambiar las consultas de la línea base.
        Long reporter = jdbc.queryForObject("select min(id) from users", Long.class);
        Incident incident = incidents.save(Incident.report(new ReportIncidentCommand("Rango de prioridad", null, null,
                36.72, -4.42, LocationSource.MAP, null), reporter, REFERENCE));
        Long id = incident.getId();
        try {
            // then: sin prioridad vale 4, y Hibernate no escribió la columna (si lo hubiera hecho, PostgreSQL habría
            // rechazado el INSERT de una columna generada)
            assertThat(rankInDatabase(id)).isEqualTo(4);

            // when / then: cada cambio de prioridad deja el rango del CASE de las consultas
            for (IncidentPriority priority : IncidentPriority.values()) {
                Incident current = incidents.findById(id).orElseThrow();
                current.changePriority(priority, REFERENCE.plusSeconds(60));
                incidents.save(current);

                assertThat(rankInDatabase(id)).as("priority_rank con %s", priority).isEqualTo(rank(priority));
            }
        } finally {
            jdbc.update("delete from incidents where id = ?", id);
        }
    }

    // ---------------------------------------------------------------- las consultas

    /** Cada consulta con su nombre, en un orden fijo, y con los ids que devuelve. */
    Map<String, List<Long>> runQueries() {
        Map<String, List<Long>> results = new LinkedHashMap<>();
        staffInbox(results);
        map(results);
        duplicates(results);
        citizenReports(results);
        attachmentsAndComments(results);
        results.forEach((query, ids) -> assertThat(ids).as("%s devuelve filas", query).isNotEmpty());
        return results;
    }

    /** C1 (findStaffCandidates): sin filtros, con categoría, prioridad y fechas, y con dos cursores. */
    void staffInbox(Map<String, List<Long>> results) {
        Filters filters = busiestFilters();
        List<Incident> first = staff(false, filters, null, 21);
        assertThat(first).as("C1 sin filtros llena la página").hasSize(21);
        List<Incident> all = staff(false, filters, null, 1_000);
        assertThat(all.size()).as("C1: la carga tiene más de una página").isGreaterThan(2 * PAGE);
        Incident early = first.get(PAGE - 1);
        Incident deep = all.get(all.size() / 2);
        List<Incident> earlyPage = staff(false, filters, cursorOf(early), 21);
        List<Incident> deepPage = staff(false, filters, cursorOf(deep), 21);

        results.put("c1-staff-first", ids(first));
        results.put("c1-staff-all", ids(all));
        results.put("c1-staff-filtered", ids(staff(true, filters, null, 21)));
        results.put("c1-staff-cursor-early", ids(earlyPage));
        results.put("c1-staff-cursor-deep", ids(deepPage));
        assertThat(earlyPage).as("C1 con cursor llena la página").hasSize(21);
        assertThat(deepPage).as("C1 con cursor profundo llena la página").hasSize(21);
    }

    /** C2 (findMapCandidates): caja del centro y de toda la ciudad, con y sin filtros, y con un límite más corto. */
    void map(Map<String, List<Long>> results) {
        Filters filters = busiestFilters();
        List<Long> city = mapIds(CITY_BOX, false, filters, Set.of(), 501);
        List<Long> filteredCity = mapIds(CITY_BOX, true, filters, Set.of(), 501);
        Set<Long> excluded = Set.of(filteredCity.get(0));

        results.put("c2-map-center", mapIds(CENTER_BOX, false, filters, Set.of(), 501));
        results.put("c2-map-city", city);
        results.put("c2-map-city-limit-50", mapIds(CITY_BOX, false, filters, Set.of(), 50));
        results.put("c2-map-city-filtered", filteredCity);
        results.put("c2-map-city-filtered-excluding", mapIds(CITY_BOX, true, filters, excluded, 501));
        assertThat(results.get("c2-map-city-limit-50")).as("C2 con el límite de 50").hasSize(50);
        assertThat(results.get("c2-map-city-filtered-excluding")).doesNotContainAnyElementsOf(excluded);
    }

    /**
     * C3 (findOpenInBoundingBox): sin ORDER BY, así que el orden no está definido y se compara ordenado por id. Una
     * caja de 100 m alrededor de la incidencia con más abiertas cerca (el uso real) y otra de toda la ciudad.
     */
    void duplicates(Map<String, List<Long>> results) {
        Map<String, Object> center = jdbc.queryForObject("""
                select a.id, a.latitude, a.longitude, a.created_at
                from incidents a
                         join incidents b on b.id <> a.id
                    and b.status not in ('RESOLVED', 'CLOSED', 'REJECTED')
                    and b.created_at >= a.created_at - interval '30 days'
                    and b.latitude between a.latitude - 0.0009 and a.latitude + 0.0009
                    and b.longitude between a.longitude - 0.0012 and a.longitude + 0.0012
                where a.status not in ('RESOLVED', 'CLOSED', 'REJECTED')
                group by a.id order by count(*) desc, a.id limit 1""",
                (rs, row) -> Map.<String, Object>of("id", rs.getLong("id"), "latitude", rs.getDouble("latitude"),
                        "longitude", rs.getDouble("longitude"),
                        "created_at", rs.getObject("created_at", OffsetDateTime.class)));
        double latitude = (Double) center.get("latitude");
        double longitude = (Double) center.get("longitude");
        double dLat = 100 / METERS_PER_DEGREE;
        double dLon = dLat / Math.cos(Math.toRadians(latitude));
        Instant since = ((OffsetDateTime) center.get("created_at")).toInstant().minus(30, ChronoUnit.DAYS);

        results.put("c3-duplicates-100m", sorted(incidents.findOpenInBoundingBox(
                (Long) center.get("id"), since, latitude - dLat, latitude + dLat, longitude - dLon, longitude + dLon)));
        results.put("c3-duplicates-city", sorted(incidents.findOpenInBoundingBox(
                1L, REFERENCE.minus(365, ChronoUnit.DAYS), CITY_BOX.minLatitude(), CITY_BOX.maxLatitude(),
                CITY_BOX.minLongitude(), CITY_BOX.maxLongitude())));
    }

    /** C4 (findCitizenReports): los dos órdenes, una página con cursor, una profunda y los filtros de estado y categoría. */
    void citizenReports(Map<String, List<Long>> results) {
        long reporter = jdbc.queryForObject(
                "select id from users where email = 'ciudadano@urbanpulse.dev'", Long.class);
        Map<String, Object> busiest = jdbc.queryForMap("""
                select status, category_id from incidents where reporter_id = ?
                group by status, category_id order by count(*) desc, status, category_id limit 1""", reporter);
        IncidentStatus status = IncidentStatus.valueOf((String) busiest.get("status"));
        long category = (Long) busiest.get("category_id");
        var desc = new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_DESC);
        var asc = new CitizenReportCriteria(null, null, CitizenReportCriteria.Order.CREATED_AT_ASC);

        List<IncidentSummary> descFirst = incidents.findCitizenReports(reporter, desc, null, 21);
        List<IncidentSummary> descCursor = incidents.findCitizenReports(reporter, desc, cursorOf(descFirst.get(PAGE - 1)), 21);
        List<IncidentSummary> descDeep = incidents.findCitizenReports(reporter, desc, cursorOf(descCursor.get(PAGE - 1)), 21);
        List<IncidentSummary> ascFirst = incidents.findCitizenReports(reporter, asc, null, 21);
        List<IncidentSummary> ascCursor = incidents.findCitizenReports(reporter, asc, cursorOf(ascFirst.get(PAGE - 1)), 21);

        results.put("c4-desc-first", reportIds(descFirst));
        results.put("c4-desc-cursor", reportIds(descCursor));
        results.put("c4-desc-deep-cursor", reportIds(descDeep));
        results.put("c4-asc-first", reportIds(ascFirst));
        results.put("c4-asc-cursor", reportIds(ascCursor));
        results.put("c4-desc-status", reportIds(incidents.findCitizenReports(reporter,
                new CitizenReportCriteria(status, null, CitizenReportCriteria.Order.CREATED_AT_DESC), null, 21)));
        results.put("c4-asc-status-category", reportIds(incidents.findCitizenReports(reporter,
                new CitizenReportCriteria(status, category, CitizenReportCriteria.Order.CREATED_AT_ASC), null, 21)));
        assertThat(descFirst).as("C4 primera página").hasSize(21);
        assertThat(descCursor).as("C4 con cursor llena la página").hasSize(21);
        assertThat(descDeep).as("C4 página profunda: el ciudadano tiene 50, quedan 10").hasSize(10);
        assertThat(ascCursor).hasSize(21);
    }

    /** C5: adjuntos y comentarios de una incidencia, primera página y con cursor (45 filas sembradas). */
    void attachmentsAndComments(Map<String, List<Long>> results) {
        List<Attachment> attachmentsFirst = attachments.findByIncidentIdOrderByCreatedAtDescIdDesc(
                C5_INCIDENT, Limit.of(21));
        Attachment attachmentCursor = attachmentsFirst.get(PAGE - 1);
        List<Comment> commentsFirst = comments.findByIncidentIdOrderByCreatedAtDescIdDesc(C5_INCIDENT, Limit.of(21));
        Comment commentCursor = commentsFirst.get(PAGE - 1);

        results.put("c5-attachments-first", attachmentsFirst.stream().map(Attachment::getId).toList());
        results.put("c5-attachments-cursor", attachments.findByIncidentIdAfter(C5_INCIDENT,
                attachmentCursor.getCreatedAt(), attachmentCursor.getId(), Limit.of(21))
                .stream().map(Attachment::getId).toList());
        results.put("c5-comments-first", commentsFirst.stream().map(Comment::getId).toList());
        results.put("c5-comments-cursor", comments.findByIncidentIdAfter(C5_INCIDENT,
                commentCursor.getCreatedAt(), commentCursor.getId(), Limit.of(21))
                .stream().map(Comment::getId).toList());
        assertThat(attachmentsFirst).hasSize(21);
        assertThat(commentsFirst).hasSize(21);
        assertThat(results.get("c5-attachments-cursor")).hasSize(21);
        assertThat(results.get("c5-comments-cursor")).hasSize(21);
    }

    // ---------------------------------------------------------------- parámetros y ayudas

    /** Categoría, prioridad y ventana de fechas con más incidencias del personal: así el filtro devuelve filas. */
    record Filters(long categoryId, IncidentPriority priority, Instant from, Instant toExclusive) {
    }

    Filters busiestFilters() {
        return jdbc.queryForObject("""
                with busiest as (
                    select category_id, priority from incidents
                    where status in ('REPORTED', 'VALIDATED', 'ASSIGNED') and priority is not null
                    group by category_id, priority order by count(*) desc, category_id, priority limit 1)
                select b.category_id, b.priority,
                       percentile_disc(0.1) within group (order by i.created_at) as from_at,
                       percentile_disc(0.9) within group (order by i.created_at) + interval '1 second' as to_at
                from busiest b
                         join incidents i on i.category_id = b.category_id and i.priority = b.priority
                    and i.status in ('REPORTED', 'VALIDATED', 'ASSIGNED')
                group by b.category_id, b.priority""",
                (rs, row) -> new Filters(rs.getLong("category_id"), IncidentPriority.valueOf(rs.getString("priority")),
                        rs.getObject("from_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("to_at", OffsetDateTime.class).toInstant()));
    }

    List<Incident> staff(boolean filtered, Filters filters, PageCursor after, int limit) {
        boolean cursor = after != null;
        Incident anchor = cursor ? incidents.findById(after.id()).orElseThrow() : null;
        return incidents.findStaffCandidates(STAFF_DEFAULT,
                filtered, filtered ? filters.categoryId() : 0L,
                filtered, filtered ? filters.from() : Instant.EPOCH,
                filtered, filtered ? filters.toExclusive() : Instant.EPOCH,
                filtered, filtered ? filters.priority() : IncidentPriority.LOW,
                cursor, cursor ? rank(anchor.getPriority()) : 0,
                cursor ? after.createdAt() : Instant.EPOCH, cursor ? after.id() : 0L,
                Limit.of(limit));
    }

    List<Long> mapIds(GeoBoundingBox box, boolean filtered, Filters filters, Set<Long> excluded, int limit) {
        return incidents.findMapCandidates(box, OPEN,
                        filtered, filtered ? filters.categoryId() : 0L,
                        filtered, filtered ? filters.from() : Instant.EPOCH,
                        filtered, filtered ? filters.toExclusive() : Instant.EPOCH,
                        filtered, filtered ? filters.priority() : IncidentPriority.LOW,
                        !excluded.isEmpty(), excluded.isEmpty() ? Set.of(0L) : excluded,
                        false, 0, Instant.EPOCH, 0L,
                        Limit.of(limit))
                .stream().map(IncidentMapCandidate::id).toList();
    }

    /** El rango de prioridad del CASE de las consultas (URGENT 0, HIGH 1, MEDIUM 2, LOW 3, sin prioridad 4). */
    static int rank(IncidentPriority priority) {
        if (priority == null) {
            return 4;
        }
        return switch (priority) {
            case URGENT -> 0;
            case HIGH -> 1;
            case MEDIUM -> 2;
            case LOW -> 3;
        };
    }

    int rankInDatabase(Long id) {
        return jdbc.queryForObject("select priority_rank from incidents where id = ?", Integer.class, id);
    }

    static PageCursor cursorOf(Incident incident) {
        return new PageCursor(incident.getCreatedAt(), incident.getId());
    }

    static List<Long> ids(List<Incident> found) {
        return found.stream().map(Incident::getId).toList();
    }

    static PageCursor cursorOf(IncidentSummary report) {
        return new PageCursor(report.createdAt(), report.id());
    }

    static List<Long> reportIds(List<IncidentSummary> found) {
        return found.stream().map(IncidentSummary::id).toList();
    }

    static List<Long> sorted(List<Incident> found) {
        List<Long> ids = new ArrayList<>(ids(found));
        Collections.sort(ids);
        return ids;
    }

    /**
     * Las dos tablas están vacías en la carga: 45 filas por tabla en la incidencia 1, con instantes repetidos de tres
     * en tres para que el desempate por id cuente. Mismos valores en cada ejecución.
     */
    static void seedAttachmentsAndComments(JdbcTemplate db) {
        db.update("""
                insert into attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256,
                                         created_at)
                select ?, (select min(id) from users), 'seed-attachment-' || lpad(n::text, 3, '0'), 'image/jpeg',
                       1000 + n, md5(n::text) || md5((n + 1)::text),
                       timestamptz '2026-10-01 08:00:00+00' + (n / 3) * interval '1 hour'
                from generate_series(1, ?) as n""", C5_INCIDENT, SEEDED_ROWS);
        db.update("""
                insert into comments (incident_id, author_id, body, created_at)
                select ?, (select min(id) from users), 'Comentario de prueba ' || n,
                       timestamptz '2026-10-01 08:00:00+00' + (n / 3) * interval '1 hour'
                from generate_series(1, ?) as n""", C5_INCIDENT, SEEDED_ROWS);
    }

    // ---------------------------------------------------------------- la línea base

    static void write(Map<String, List<Long>> results) throws IOException {
        String json = results.entrySet().stream()
                .map(entry -> "  \"%s\": [%s]".formatted(entry.getKey(),
                        entry.getValue().stream().map(String::valueOf).collect(Collectors.joining(", "))))
                .collect(Collectors.joining(",\n", "{\n", "\n}\n"));
        Files.createDirectories(BASELINE.getParent());
        Files.writeString(BASELINE, json, StandardCharsets.UTF_8);
    }

    static Map<String, List<Long>> read() throws IOException {
        String json = Files.readString(BASELINE, StandardCharsets.UTF_8);
        Map<String, Object> raw = JsonPath.parse(json).read("$");
        Map<String, List<Long>> baseline = new LinkedHashMap<>();
        raw.forEach((query, ids) -> baseline.put(query, ((List<?>) ids).stream()
                .map(Number.class::cast).map(Number::longValue).toList()));
        return baseline;
    }
}
