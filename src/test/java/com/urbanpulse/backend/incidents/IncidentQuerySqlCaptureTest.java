package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.CommentRepository;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * El SQL que Hibernate genera para las consultas C1 a C5 coincide con los ficheros de
 * scripts/volume-data/sql/explain (spec incidents/014, decisión 1): lo que analiza explain.mjs es lo que ejecuta la
 * aplicación. Los `?` se guardan como `$1`, `$2`... para poder usarlos en un PREPARE; los tipos y los valores de los
 * parámetros los fija scripts/volume-data/lib/queries.mjs. Si Hibernate genera otro SQL, regenera los ficheros con
 * ./mvnw -Dtest=IncidentQuerySqlCaptureTest -DupdateSnapshot=true test y súbelos con el PR.
 */
@SpringBootTest(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.urbanpulse.backend.incidents.IncidentQuerySqlCaptureTest$SqlCapture"})
@Import(TestcontainersConfiguration.class)
class IncidentQuerySqlCaptureTest {
    private static final Path SCRIPT_DIR = Path.of("scripts/volume-data/sql/explain");
    private static final String REGENERATE = "./mvnw -Dtest=IncidentQuerySqlCaptureTest -DupdateSnapshot=true test";
    private static final Instant NOW = Instant.parse("2026-11-10T09:30:00Z");
    private static final Set<IncidentStatus> STAFF_DEFAULT = EnumSet.of(
            IncidentStatus.REPORTED, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED);
    private static final Set<IncidentStatus> OPEN = EnumSet.of(IncidentStatus.REPORTED, IncidentStatus.VALIDATED,
            IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, IncidentStatus.REOPENED);
    private static final GeoBoundingBox BOX = new GeoBoundingBox(36.7, 36.8, -4.5, -4.4);

    @Autowired private IncidentRepository incidents;
    @Autowired private AttachmentRepository attachments;
    @Autowired private CommentRepository comments;

    @Test
    void capture_staffCandidates_matchesScriptFile() throws IOException {
        // given: la forma del SQL no depende de qué filtros estén activos (van como parámetros booleanos)
        String withoutFilters = capture(() -> incidents.findStaffCandidates(STAFF_DEFAULT,
                false, 0L, false, Instant.EPOCH, false, Instant.EPOCH, false, IncidentPriority.LOW,
                false, 0, Instant.EPOCH, 0L, Limit.of(21)));
        String withFilters = capture(() -> incidents.findStaffCandidates(STAFF_DEFAULT,
                true, 7L, true, NOW.minusSeconds(30L * 86_400), true, NOW, true, IncidentPriority.HIGH,
                true, 1, NOW.minusSeconds(3_600), 99L, Limit.of(21)));

        // when / then
        assertThat(withFilters).isEqualTo(withoutFilters);
        verify("c1-staff-candidates.sql", withFilters);
    }

    @Test
    void capture_mapCandidates_matchesScriptFile() throws IOException {
        // given
        String withoutFilters = capture(() -> incidents.findMapCandidates(BOX, OPEN,
                false, 0L, false, Instant.EPOCH, false, Instant.EPOCH, false, IncidentPriority.LOW,
                false, Set.of(0L), false, 0, Instant.EPOCH, 0L, Limit.of(501)));
        String withFilters = capture(() -> incidents.findMapCandidates(BOX, OPEN,
                true, 7L, true, NOW.minusSeconds(30L * 86_400), true, NOW, true, IncidentPriority.HIGH,
                true, Set.of(5L), true, 1, NOW, 9L, Limit.of(501)));

        // when / then
        assertThat(withFilters).isEqualTo(withoutFilters);
        verify("c2-map-candidates.sql", withFilters);
    }

    @Test
    void capture_openInBoundingBox_matchesScriptFile() throws IOException {
        // given / when
        String sql = capture(() -> incidents.findOpenInBoundingBox(
                1L, NOW.minusSeconds(30L * 86_400), 36.700, 36.701, -4.400, -4.399));

        // then
        verify("c3-open-in-bounding-box.sql", sql);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("citizenReportForms")
    void capture_citizenReports_matchesScriptFile(String file, CitizenReportCriteria criteria, PageCursor after)
            throws IOException {
        // given / when
        String sql = capture(() -> incidents.findCitizenReports(1L, criteria, after, 21));

        // then
        verify(file, sql);
    }

    @Test
    void capture_attachmentsAndComments_matchScriptFiles() throws IOException {
        // given
        PageCursor after = new PageCursor(NOW, 99L);

        // when
        String attachmentsFirst = capture(() ->
                attachments.findByIncidentIdOrderByCreatedAtDescIdDesc(1L, Limit.of(21)));
        String attachmentsNext = capture(() -> attachments.findByIncidentIdAfter(1L, after.createdAt(), after.id(),
                Limit.of(21)));
        String commentsFirst = capture(() -> comments.findByIncidentIdOrderByCreatedAtDescIdDesc(1L, Limit.of(21)));
        String commentsNext = capture(() -> comments.findByIncidentIdAfter(1L, after.createdAt(), after.id(),
                Limit.of(21)));

        // then
        verify("c5-attachments-first.sql", attachmentsFirst);
        verify("c5-attachments-cursor.sql", attachmentsNext);
        verify("c5-comments-first.sql", commentsFirst);
        verify("c5-comments-cursor.sql", commentsNext);
    }

    /** Cada forma de C4: orden, filtros presentes y primera página o página con cursor. */
    static Stream<Arguments> citizenReportForms() {
        PageCursor cursor = new PageCursor(NOW, 99L);
        List<Arguments> forms = new ArrayList<>();
        for (var order : CitizenReportCriteria.Order.values()) {
            String direction = order == CitizenReportCriteria.Order.CREATED_AT_DESC ? "desc" : "asc";
            for (boolean withStatus : new boolean[]{false, true}) {
                for (boolean withCategory : new boolean[]{false, true}) {
                    String filters = (withStatus ? "status" : "") + (withStatus && withCategory ? "-" : "")
                            + (withCategory ? "category" : "");
                    var criteria = new CitizenReportCriteria(
                            withStatus ? IncidentStatus.VALIDATED : null, withCategory ? 7L : null, order);
                    for (boolean withCursor : new boolean[]{false, true}) {
                        forms.add(Arguments.of(
                                "c4-citizen-reports-" + direction + "-" + (filters.isEmpty() ? "none" : filters)
                                        + (withCursor ? "-cursor" : "-first") + ".sql",
                                criteria, withCursor ? cursor : null));
                    }
                }
            }
        }
        return forms.stream();
    }

    /** El único SELECT que lanza la llamada, con `?` convertidos en `$1`, `$2`... (sin tocar los literales). */
    private static String capture(Runnable call) {
        SqlCapture.QUERIES.set(new ArrayList<>());
        try {
            call.run();
            assertThat(SqlCapture.QUERIES.get()).singleElement();
            return numberParameters(SqlCapture.QUERIES.get().get(0));
        } finally {
            SqlCapture.QUERIES.remove();
        }
    }

    static String numberParameters(String sql) {
        StringBuilder out = new StringBuilder(sql.length() + 16);
        boolean inLiteral = false;
        int next = 1;
        for (char c : sql.toCharArray()) {
            if (c == '\'') {
                inLiteral = !inLiteral;
            }
            if (c == '?' && !inLiteral) {
                out.append('$').append(next++);
            } else {
                out.append(c);
            }
        }
        return out.toString().strip() + "\n";
    }

    /** Sin -DupdateSnapshot falla si el fichero no existe o difiere; con él lo reescribe (LF, también en Windows). */
    private static void verify(String file, String sql) throws IOException {
        Path path = SCRIPT_DIR.resolve(file);
        if (Boolean.getBoolean("updateSnapshot")) {
            Files.createDirectories(SCRIPT_DIR);
            Files.writeString(path, sql, StandardCharsets.UTF_8);
            return;
        }
        if (Files.notExists(path)) {
            fail("No existe " + path + ". Genérala con: " + REGENERATE);
        }
        String expected = Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertThat(sql)
                .as("El SQL de Hibernate ya no coincide con %s. Si el cambio es intencionado, regenera con: %s",
                        path, REGENERATE)
                .isEqualTo(expected);
    }

    public static class SqlCapture implements StatementInspector {
        static final ThreadLocal<List<String>> QUERIES = new ThreadLocal<>();

        @Override
        public String inspect(String sql) {
            if (QUERIES.get() != null) {
                QUERIES.get().add(sql);
            }
            return sql;
        }
    }
}
