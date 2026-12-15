package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * El SQL que Hibernate genera para el ámbito del técnico (spec incidents/011) coincide con los ficheros de
 * scripts/volume-data/sql/visible-among: lo que mide visible-among-cost.mjs es lo que ejecuta la aplicación. Son las dos
 * lecturas de {@link AssignmentTechnicianIncidentAccess#visibleAmong}: las asignaciones vigentes del lote y los
 * departamentos del técnico. Los `?` se guardan como `$1`, `$2`... para poder usarlos en un PREPARE. Los ficheros llevan
 * un id y un departamento; con N ids Hibernate genera N parámetros, y el script los expande (lo comprueba
 * {@link #capture_inListGrowsWithTheCollection_oneParameterPerId}). Si Hibernate genera otro SQL, regenera con
 * ./mvnw -Dtest=AssignmentQuerySqlCaptureTest -DupdateSnapshot=true test y sube los ficheros con la PR.
 */
@SpringBootTest(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.urbanpulse.backend.lifecycle.AssignmentQuerySqlCaptureTest$SqlCapture"})
@Import(TestcontainersConfiguration.class)
class AssignmentQuerySqlCaptureTest {

    private static final Path SCRIPT_DIR = Path.of("scripts/volume-data/sql/visible-among");
    private static final String REGENERATE = "./mvnw -Dtest=AssignmentQuerySqlCaptureTest -DupdateSnapshot=true test";

    @Autowired
    private AssignmentRepository assignments;

    @Autowired
    private UserDirectory userDirectory;

    @Test
    void capture_activeAssignmentsOfTheBatch_matchesScriptFile() throws IOException {
        // given / when
        String sql = capture(() -> assignments.findActiveIncidentIdsIn(List.of(1L), List.of(1L)));

        // then
        verify("v1-visible-among-assignments.sql", sql);
    }

    @Test
    void capture_departmentsOfTheTechnician_matchesScriptFile() throws IOException {
        // given / when
        String sql = capture(() -> userDirectory.departmentIdsOf(1L));

        // then
        verify("v2-department-ids-of.sql", sql);
    }

    @Test
    void capture_inListGrowsWithTheCollection_oneParameterPerId() {
        // given / when
        String sql = capture(() -> assignments.findActiveIncidentIdsIn(List.of(1L, 2L, 3L), List.of(4L, 5L)));

        // then: el script sustituye `in ($1)` y `in ($2)` por listas así, sin relleno hasta una potencia de dos
        assertThat(sql).contains("incident_id in ($1,$2,$3)").contains("department_id in ($4,$5)");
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
