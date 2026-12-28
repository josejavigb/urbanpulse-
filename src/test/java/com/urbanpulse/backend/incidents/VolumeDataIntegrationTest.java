package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Carga de datos por SQL (spec incidents/010) con PostgreSQL 16 real: ejecuta el mismo SQL que
 * {@code scripts/volume-data/volume.mjs}, con psql dentro del contenedor, sobre el esquema de Flyway del proyecto.
 * <p>
 * Los datos se cargan antes de que arranque la aplicación, que se conecta a la base generada (criterios 4, 7 y 10).
 * Por eso este test tiene su propio contenedor, en vez de {@code TestcontainersConfiguration}. Si una migración nueva
 * deja el SQL de la carga sin cuadrar, falla aquí, en el CI de esa migración.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumeDataIntegrationTest {

    static final Path SCRIPT_DIR = Path.of("scripts", "volume-data");
    static final int SIZE = 1_000;
    static final int SEED = 42;
    static final String REFERENCE_DATE = "2026-11-01";

    /** La base con la que arranca la aplicación. */
    static final String APP_DB = "volume_app";
    /** Otra generación con los mismos parámetros, para comparar (criterio 2). */
    static final String SECOND_DB = "volume_second";
    /** 10.000 incidencias, para las proporciones (criterio 8). */
    static final String LARGE_DB = "volume_large";
    static final int LARGE_SIZE = 10_000;
    /** El tamaño de demo (criterio 9). */
    static final String DEMO_DB = "volume_demo";
    static final int DEMO_SIZE = 2_000;
    /** Plantilla con el nombre que usa restore, copia de la segunda generación (criterio 5). */
    static final String TEMPLATE_DB = "urbanpulse_ref_" + SIZE;
    /** Contraseña de los usuarios del perfil dev (db/seed/afterMigrate.sql), con los que inicia sesión el kit. */
    static final String DEV_PASSWORD = "urbanpulse-dev";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeAll
    static void generateDatasets() throws Exception {
        POSTGRES.start();
        generate(APP_DB, SIZE, SEED);
        generate(SECOND_DB, SIZE, SEED);
        generate(LARGE_DB, LARGE_SIZE, SEED);
        generate(DEMO_DB, DEMO_SIZE, SEED);
        psql("postgres", "-c", "create database " + TEMPLATE_DB + " template " + SECOND_DB);
    }

    @DynamicPropertySource
    static void appDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> jdbcUrl(APP_DB));
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    // ---------------------------------------------------------------- criterio 1 y 6

    @Test
    void generate_createsExactlyTheSizeWithDatesInTheYearBeforeTheReference() {
        // when
        Map<String, Object> incidents = jdbc.queryForMap("""
                select count(*) as total,
                       min(created_at) >= date '2026-11-01' - 365 as from_ok,
                       max(created_at) < date '2026-11-01' as to_ok
                from incidents""");

        // then
        assertThat(incidents).containsEntry("total", (long) SIZE).containsEntry("from_ok", true)
                .containsEntry("to_ok", true);
    }

    @Test
    void datasetInfo_containsTheInputsTheCountsAndTheFingerprint() {
        // when
        Map<String, Object> info = jdbc.queryForMap("""
                select seed, size, reference_date::text as reference_date, script_version, flyway_version,
                       generated_at is not null as has_generated_at,
                       (table_counts ->> 'incidents')::int as incidents,
                       (table_counts ->> 'status_changes')::int = (select count(*) from status_changes) as counts_ok,
                       distribution ? 'finalStatus' as has_distribution,
                       fingerprint ~ '^[0-9a-f]{64}$' as fingerprint_ok,
                       flyway_version = (select max(version) from flyway_schema_history where success) as last_migration
                from dataset_info""");

        // then
        assertThat(info).containsEntry("seed", (long) SEED).containsEntry("size", SIZE)
                .containsEntry("reference_date", REFERENCE_DATE).containsEntry("script_version", "3")
                .containsEntry("has_generated_at", true).containsEntry("incidents", SIZE)
                .containsEntry("counts_ok", true).containsEntry("has_distribution", true)
                .containsEntry("fingerprint_ok", true).containsEntry("last_migration", true);
    }

    // ---------------------------------------------------------------- criterio 2

    @Test
    void generate_twiceWithTheSameInputs_givesTheSameFingerprintAndSummary() {
        // when
        JdbcTemplate second = jdbcFor(SECOND_DB);

        // then
        assertThat(fingerprint(second)).isEqualTo(fingerprint(jdbc));
        assertThat(summary(second)).isEqualTo(summary(jdbc)).isNotEmpty();
    }

    @Test
    void generate_twiceWithTheSameInputs_gives50SampleIncidentsWithTheSameStateDepartmentAndHistory() {
        // given: 50 incidencias fijas, repartidas por todos los ids
        List<Long> sample = Stream.iterate(1L, id -> id + SIZE / 50).limit(50).toList();
        JdbcTemplate second = jdbcFor(SECOND_DB);

        // when
        List<Map<String, Object>> first = sampleRows(jdbc, sample);
        List<Map<String, Object>> other = sampleRows(second, sample);

        // then
        assertThat(first).hasSizeGreaterThan(50).isEqualTo(other);
    }

    // ---------------------------------------------------------------- criterio 3

    @Test
    void verify_onGeneratedData_findsNoRowBreakingAnyRule() throws Exception {
        // when
        Map<Integer, Integer> violations = verify(APP_DB);

        // then
        assertThat(violations).hasSize(8).allSatisfy((rule, rows) -> assertThat(rows).as("regla %d", rule).isZero());
    }

    @ParameterizedTest(name = "regla {0}")
    @CsvSource(delimiter = ';', value = {
            "1;update incidents set status = 'VALIDATED' where id = (select min(id) from incidents where status = 'CLOSED')",
            "2;update assignments set started_at = started_at - interval '400 days' where id = (select min(id) from assignments)",
            "3;update assignments set ended_at = started_at + interval '1 second' where id = (select min(id) from assignments where ended_at is null)",
            "4;update assignments set department_id = department_id % 6 + 1 where id = (select min(id) from assignments)",
            "5;update status_changes set actor_id = (select min(id) from users where role = 'TECHNICIAN') where id = (select min(id) from status_changes where to_status = 'VALIDATED')",
            "6;update notifications set recipient_id = (select min(id) from users where role = 'OPERATOR') where id = (select min(id) from notifications)",
            "7;delete from duplicate_candidates where id = (select id from duplicate_candidates order by id limit 1)",
            "8;update reports set reporter_id = reporter_id + 1 where id = (select min(id) from reports)"
    })
    void verify_withOneRowBrokenOnPurpose_reportsThatRuleOnly(int rule, String breakOneRow) throws Exception {
        // given: una copia de la segunda generación con una fila estropeada
        String copy = "volume_broken_" + rule;
        psql("postgres", "-c", "create database " + copy + " template " + SECOND_DB);
        // Solo en esta copia: la regla 5 estropea un historial que la base no deja cambiar (spec lifecycle/023)
        psql(copy, "-c", "alter table status_changes disable trigger status_changes_append_only");
        psql(copy, "-c", breakOneRow);

        // when
        Map<Integer, Integer> violations = verify(copy);

        // then
        assertThat(brokenRules(violations)).isEqualTo(Set.of(rule));
    }

    @Test
    void verify_acceptsRejectingAnAssignedAndReturningButNotATechnicianAssigning() throws Exception {
        // given (spec lifecycle/027, criterio 24): en una copia, el operador rechaza una asignada y el técnico
        // devuelve una en curso, con los mismos cambios que guarda la aplicación
        String copy = "volume_reject_return";
        psql("postgres", "-c", "create database " + copy + " template " + SECOND_DB);
        psql(copy, "-c", """
                with target as (select i.id, max(sc.created_at) + interval '1 millisecond' as at
                                from incidents i join status_changes sc on sc.incident_id = i.id
                                where i.id = (select min(id) from incidents where status = 'ASSIGNED')
                                group by i.id),
                     updated as (update incidents i set status = 'REJECTED' from target t where i.id = t.id)
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                select t.id, (select min(id) from users where role = 'OPERATOR'), 'ASSIGNED', 'REJECTED', 'Es privada', t.at
                from target t""");
        psql(copy, "-c", """
                with target as (select a.*, sc.at
                                from assignments a
                                         join lateral (select max(created_at) + interval '1 millisecond' as at
                                                       from status_changes where incident_id = a.incident_id) sc on true
                                where a.ended_at is null
                                  and a.incident_id = (select min(id) from incidents where status = 'IN_PROGRESS')),
                     updated as (update incidents i set status = 'ASSIGNED' from target t where i.id = t.incident_id)
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                select t.incident_id, t.technician_id, 'IN_PROGRESS', 'ASSIGNED', 'Falta una pieza', t.at
                from target t""");
        // La asignación del técnico termina y se crea otra en el mismo departamento
        psql(copy, "-c", """
                with change as (select incident_id, created_at from status_changes
                                where from_status = 'IN_PROGRESS' and to_status = 'ASSIGNED')
                update assignments a set ended_at = c.created_at
                from change c where a.incident_id = c.incident_id and a.ended_at is null""");
        psql(copy, "-c", """
                insert into assignments (incident_id, department_id, assigned_by, started_at)
                select a.incident_id, a.department_id, a.assigned_by, c.created_at
                from assignments a
                         join status_changes c on c.incident_id = a.incident_id and c.created_at = a.ended_at
                where c.from_status = 'IN_PROGRESS' and c.to_status = 'ASSIGNED'""");
        JdbcTemplate changed = jdbcFor(copy);
        assertThat(changed.queryForObject("""
                select count(*) from status_changes
                where (from_status, to_status) in (('ASSIGNED', 'REJECTED'), ('IN_PROGRESS', 'ASSIGNED'))""", Long.class))
                .isEqualTo(2);

        // when / then: solo cambia el recuento de filas de dataset_info (regla 7)
        assertThat(brokenRules(verify(copy))).isEqualTo(Set.of(7));

        // when / then: un técnico no puede asignar una validada
        psql(copy, "-c", "alter table status_changes disable trigger status_changes_append_only");
        psql(copy, "-c", """
                update status_changes set actor_id = (select min(id) from users where role = 'TECHNICIAN')
                where id = (select min(id) from status_changes where from_status = 'VALIDATED' and to_status = 'ASSIGNED')""");
        assertThat(brokenRules(verify(copy))).isEqualTo(Set.of(5, 7));
    }

    private static Set<Integer> brokenRules(Map<Integer, Integer> violations) {
        return violations.entrySet().stream().filter(entry -> entry.getValue() > 0).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    // ---------------------------------------------------------------- criterio 4

    @Test
    void smoke_citizenReadsListDetailHistoryAndNotifications() throws Exception {
        // given: incidencias del ciudadano del perfil dev, elegidas con la semilla
        String token = token("ciudadano@urbanpulse.dev");
        List<Long> sample = sample("""
                select i.id from incidents i join users u on u.id = i.reporter_id
                where u.email = 'ciudadano@urbanpulse.dev' order by i.id""", 5);

        // when / then: dos páginas de "mis incidencias", y el detalle y el historial de la muestra
        String page = mvc.perform(get("/api/v1/incidents").param("reporter", "me").param("pageSize", "20")
                        .header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(20))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/v1/incidents").param("reporter", "me").param("pageSize", "20")
                        .param("pageToken", JsonPath.<String>read(page, "$.nextPageToken"))
                        .header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(20));
        for (Long id : sample) {
            mvc.perform(get("/api/v1/incidents/{id}", id).header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
            mvc.perform(get("/api/v1/incidents/{id}/status-changes", id).header("Authorization", token))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/notifications").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isNotEmpty());
        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", token))
                .andExpect(status().isOk());
    }

    @Test
    void smoke_staffReadsDetailHistoryAssignmentsAndInbox() throws Exception {
        // given
        String token = token("operador@urbanpulse.dev");
        List<Long> sample = sample("select id from incidents order by id", 5);
        Long busiestDepartment = jdbc.queryForObject("""
                select department_id from assignments where ended_at is null
                group by department_id order by count(*) desc, department_id limit 1""", Long.class);

        // when / then
        for (Long id : sample) {
            mvc.perform(get("/api/v1/incidents/{id}", id).header("Authorization", token)).andExpect(status().isOk());
            mvc.perform(get("/api/v1/incidents/{id}/status-changes", id).header("Authorization", token))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/v1/incidents/{id}/assignments", id).header("Authorization", token))
                    .andExpect(status().isOk());
        }
        for (Map<String, String> filters : List.of(
                Map.<String, String>of(),
                Map.of("statuses", "REPORTED,VALIDATED"),
                // La bandeja filtra por departamento dentro de cada página: con los estados que tienen asignación
                Map.of("departmentId", busiestDepartment.toString(), "statuses", "ASSIGNED,IN_PROGRESS"),
                Map.of("createdFrom", "2026-06-01", "createdTo", "2026-06-30", "priority", "HIGH",
                        "statuses", "ASSIGNED,IN_PROGRESS,RESOLVED,CLOSED"))) {
            var request = get("/api/v1/search/incidents").header("Authorization", token);
            filters.forEach(request::param);
            mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.items").isNotEmpty());
        }
    }

    /**
     * Va la última: cambia la base de la aplicación, y las demás comprobaciones la leen tal como sale de la carga.
     */
    @Test
    @Order(Integer.MAX_VALUE)
    void smoke_validTransitionsOnSampleIncidents_succeed() throws Exception {
        // given: incidencias elegidas con la semilla en cada estado de partida
        String operator = token("operador@urbanpulse.dev");
        String technician = token("tecnico@urbanpulse.dev");
        List<Long> reported = sample("select id from incidents where status = 'REPORTED' order by id", 3);
        // :start solo deja empezar las incidencias de los departamentos del técnico (spec lifecycle/010)
        List<Long> assigned = sample("""
                select i.id from incidents i
                join assignments a on a.incident_id = i.id and a.ended_at is null
                join user_departments ud on ud.department_id = a.department_id
                join users u on u.id = ud.user_id and u.email = 'tecnico@urbanpulse.dev'
                where i.status = 'ASSIGNED' order by i.id""", 3);
        List<Long> resolved = sample("select id from incidents where status = 'RESOLVED' order by id", 3);

        // when / then
        for (Long id : reported) {
            mvc.perform(post("/api/v1/incidents/{id}:validate", id).header("Authorization", operator)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Comprobada\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VALIDATED"));
        }
        for (Long id : assigned) {
            mvc.perform(post("/api/v1/incidents/{id}:start", id).header("Authorization", technician))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
            mvc.perform(post("/api/v1/incidents/{id}:resolve", id).header("Authorization", technician)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Terminada\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"));
        }
        for (Long id : resolved) {
            mvc.perform(post("/api/v1/incidents/{id}:close", id).header("Authorization", operator)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Comprobada en la zona\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        }
    }

    // ---------------------------------------------------------------- criterio 5

    @Test
    void restore_thenChangeTheCopy_thenRestoreAgain_leavesTheCopyAsAtFirstAndTheTemplateIntact() throws Exception {
        // given
        String work = "volume_work";
        String templateBefore = datasetInfo(jdbcFor(TEMPLATE_DB));
        Map<String, Object> incidentBefore = incident(jdbcFor(TEMPLATE_DB), 1L);

        // when: restaurar, cambiar una incidencia en la copia y volver a restaurar
        restoreSql(work, TEMPLATE_DB);
        assertThat(datasetInfo(jdbcFor(work))).isEqualTo(templateBefore);
        jdbcFor(work).update("update incidents set status = 'REJECTED', title = 'Cambiada' where id = 1");
        assertThat(incident(jdbcFor(work), 1L)).isNotEqualTo(incidentBefore);
        restoreSql(work, TEMPLATE_DB);

        // then
        assertThat(incident(jdbcFor(work), 1L)).isEqualTo(incidentBefore);
        assertThat(datasetInfo(jdbcFor(work))).isEqualTo(templateBefore);
        assertThat(datasetInfo(jdbcFor(TEMPLATE_DB))).isEqualTo(templateBefore);
        assertThat(incident(jdbcFor(TEMPLATE_DB), 1L)).isEqualTo(incidentBefore);
    }

    @Test
    void restore_withASessionOpenOnTheTemplate_failsWithoutDroppingTheWorkDatabase() throws Exception {
        // given: una base de trabajo ya restaurada y una sesión abierta en la plantilla
        String work = "volume_busy_work";
        restoreSql(work, TEMPLATE_DB);
        try (Connection session = DriverManager.getConnection(jdbcUrl(TEMPLATE_DB), POSTGRES.getUsername(),
                POSTGRES.getPassword())) {
            // when
            ExecResult result = runRestoreSql(work, TEMPLATE_DB);

            // then
            assertThat(result.getExitCode()).isNotZero();
            assertThat(result.getStderr()).contains("tiene sesiones abiertas");
        }
        assertThat(datasetInfo(jdbcFor(work))).isEqualTo(datasetInfo(jdbcFor(TEMPLATE_DB)));
    }

    @ParameterizedTest(name = "{0} desde {1}")
    @CsvSource({
            "urbanpulse_ref_1000, urbanpulse_ref_1000",
            "urbanpulse_ref_9999, urbanpulse_ref_1000",
            "postgres, urbanpulse_ref_1000",
            "template1, urbanpulse_ref_1000",
            "volume_other_work, volume_second"
    })
    void restore_refusesToReplaceATemplateOrASystemDatabaseOrToCopyFromANonTemplate(String work, String template)
            throws Exception {
        // given
        String before = datasetInfo(jdbcFor(TEMPLATE_DB));

        // when
        ExecResult result = runRestoreSql(work, template);

        // then: no toca ninguna base
        assertThat(result.getExitCode()).isNotZero();
        assertThat(result.getStderr()).contains("restore solo reemplaza la base de trabajo configurada");
        assertThat(datasetInfo(jdbcFor(TEMPLATE_DB))).isEqualTo(before);
        assertThat(datasetInfo(jdbcFor(SECOND_DB))).isEqualTo(before);
    }

    // ---------------------------------------------------------------- criterio 7

    @Test
    void appStartup_onGeneratedData_leavesEventPublicationEmpty() {
        // when: la aplicación ya ha arrancado contra la base generada
        Long publications = jdbc.queryForObject("select count(*) from event_publication", Long.class);

        // then
        assertThat(publications).isZero();
    }

    // ---------------------------------------------------------------- criterio 11 y decisión 10

    @Test
    void generatedUsers_onlyTheFirst50CitizensAndAllGeneratedStaffLogInWithTheDevPassword() throws Exception {
        // given: con 1.000 incidencias hay 100 ciudadanos generados, así que el número 51 existe
        Long citizens = jdbc.queryForObject("""
                select count(*) from users where role = 'CITIZEN' and email like '%@volumen.urbanpulse.invalid'""",
                Long.class);
        assertThat(citizens).isGreaterThan(50);

        // then: los 50 primeros ciudadanos y todo el personal generado tienen un hash BCrypt; los demás, no
        Map<String, Object> withHash = jdbc.queryForMap("""
                select count(*) filter (where role = 'CITIZEN') as citizens,
                       count(*) filter (where role = 'CITIZEN'
                                          and substring(email from '^carga-citizen-([0-9]{7})@')::integer <= 50) as first_citizens,
                       count(*) filter (where role = 'OPERATOR') as operators,
                       count(*) filter (where role = 'TECHNICIAN') as technicians,
                       count(*) filter (where role not in ('CITIZEN', 'OPERATOR', 'TECHNICIAN')) as others
                from users
                where email like '%@volumen.urbanpulse.invalid' and password_hash ~ '^\\$2[aby]\\$'""");
        assertThat(withHash).containsEntry("citizens", 50L).containsEntry("first_citizens", 50L)
                .containsEntry("operators", 10L).containsEntry("technicians", 30L).containsEntry("others", 0L);

        // and: entran con la contraseña del perfil dev, también con el dominio .invalid
        for (String email : List.of("carga-citizen-0000001@volumen.urbanpulse.invalid",
                "carga-citizen-0000050@volumen.urbanpulse.invalid", "carga-operator-0000001@volumen.urbanpulse.invalid",
                "carga-technician-0000030@volumen.urbanpulse.invalid")) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\",\"password\":\"urbanpulse-dev\"}".formatted(email)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accessToken").isNotEmpty());
        }

        // and: el ciudadano 51 sigue sin poder entrar, ni con la contraseña del perfil dev ni con su valor guardado
        String citizen51 = "carga-citizen-0000051@volumen.urbanpulse.invalid";
        String stored = jdbc.queryForObject("select password_hash from users where email = ?", String.class, citizen51);
        for (String password : List.of(stored, "urbanpulse-dev")) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(citizen51, password)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }

    @Test
    void devCitizen_reportsExactly50Incidents() {
        // when
        Long reported = jdbc.queryForObject("""
                select count(*) from incidents i join users u on u.id = i.reporter_id
                where u.email = 'ciudadano@urbanpulse.dev'""", Long.class);

        // then
        assertThat(reported).isEqualTo(50);
    }

    // ---------------------------------------------------------------- "Datos": reaperturas y cierre automático

    @Test
    void history_hasReopeningsByTheOwnCitizenWithoutNotification() {
        // when
        Map<String, Object> reopenings = jdbc.queryForMap("""
                select count(*) as total,
                       count(*) filter (where sc.actor_id = i.reporter_id) as by_reporter,
                       count(n.id) as notified
                from status_changes sc
                         join incidents i on i.id = sc.incident_id
                         left join notifications n on n.incident_id = sc.incident_id and n.created_at = sc.created_at
                where sc.to_status = 'REOPENED'""");

        // then
        assertThat((Long) reopenings.get("total")).isPositive();
        assertThat(reopenings.get("by_reporter")).isEqualTo(reopenings.get("total"));
        assertThat(reopenings).containsEntry("notified", 0L);
    }

    @Test
    void history_hasAutomaticClosesWithoutActor() {
        // when
        Map<String, Object> closes = jdbc.queryForMap("""
                select count(*) filter (where actor_id is null) as automatic,
                       count(*) filter (where actor_id is null and reason like 'Cierre automático por plazo%') as with_reason
                from status_changes where to_status = 'CLOSED'""");

        // then
        assertThat((Long) closes.get("automatic")).isPositive();
        assertThat(closes.get("with_reason")).isEqualTo(closes.get("automatic"));
    }

    // ---------------------------------------------------------------- regla de la spec lifecycle/010 (D-L21, #328)

    @Test
    @Tag("regression")
    void history_startsAndAssignmentsOnlyByTechniciansOfTheAssignedDepartment() {
        // when: quien empieza cada ciclo, frente a la asignación activa en ese momento, y el técnico de cada
        // asignación, fuera de los departamentos de esa asignación (user_departments)
        Map<String, Object> outside = jdbc.queryForMap("""
                select (select count(*)
                        from status_changes sc
                                 join assignments a on a.incident_id = sc.incident_id
                                     and a.started_at <= sc.created_at
                                     and (a.ended_at is null or a.ended_at > sc.created_at)
                        where sc.to_status = 'IN_PROGRESS'
                          and not exists (select 1 from user_departments ud
                                          where ud.user_id = sc.actor_id and ud.department_id = a.department_id))
                           as starts,
                       (select count(*)
                        from assignments a
                        where a.technician_id is not null
                          and not exists (select 1 from user_departments ud
                                          where ud.user_id = a.technician_id and ud.department_id = a.department_id))
                           as assignments,
                       (select count(*) from status_changes where to_status = 'IN_PROGRESS') as total_starts""");

        // then
        assertThat((Long) outside.get("total_starts")).isPositive();
        assertThat(outside).containsEntry("starts", 0L).containsEntry("assignments", 0L);
    }

    // ---------------------------------------------------------------- criterio 9

    @Test
    void generate_demoSize_hasIncidentsResolvedLongerThanTheAutoCloseDeadlineAndDataInEveryMonth() {
        // given
        JdbcTemplate demo = jdbcFor(DEMO_DB);

        // when: resueltas cuyo último cambio es de hace más del plazo de cierre automático, y meses con altas
        Long resolvedPastDeadline = demo.queryForObject("""
                select count(*)
                from incidents i
                         cross join dataset_info d
                where i.status = 'RESOLVED'
                  and (select max(sc.created_at) from status_changes sc where sc.incident_id = i.id)
                      < (d.reference_date - (d.distribution ->> 'autoCloseDays')::int)::timestamp at time zone 'UTC'""", Long.class);
        Long monthsWithIncidents = demo.queryForObject("""
                select count(distinct to_char(created_at at time zone 'UTC', 'YYYY-MM')) from incidents""", Long.class);

        // then
        assertThat(resolvedPastDeadline).isPositive();
        assertThat(monthsWithIncidents).isEqualTo(12);
    }

    // ---------------------------------------------------------------- criterio 8

    @Test
    void generate_with10000_keepsEveryProportionWithin2PointsOfTheDistribution() {
        // when
        List<Map<String, Object>> proportions = jdbcFor(LARGE_DB).queryForList(PROPORTIONS_SQL);

        // then
        assertThat(proportions).hasSizeGreaterThan(30).allSatisfy(row -> assertThat(
                Math.abs(((Number) row.get("actual")).doubleValue() - ((Number) row.get("expected")).doubleValue()))
                .as("%s", row).isLessThan(0.02));
    }

    @Test
    void generate_with10000_concentratesAtLeast40PercentOfActiveAssignmentsInOneDepartment() {
        // when: las que devuelve incidentIdsAssignedTo, cerradas incluidas
        Double share = jdbcFor(LARGE_DB).queryForObject("""
                select max(total)::float / sum(total)
                from (select department_id, count(*) as total from assignments where ended_at is null
                      group by department_id) as per_department""", Double.class);

        // then
        assertThat(share).isGreaterThanOrEqualTo(0.40);
    }

    // ---------------------------------------------------------------- consultas de comparación

    /** Proporción real y esperada de cada lista del reparto y de cada porcentaje suelto. */
    static final String PROPORTIONS_SQL = """
            with d as (select distribution from dataset_info),
                 shares as (select list, e.value ->> 0 as key, (e.value ->> 1)::float as expected
                            from d, unnest(array['finalStatus', 'categories', 'districts', 'locationSource',
                                                 'priority', 'duplicateStatus']) as list,
                                 jsonb_array_elements(d.distribution -> list) as e),
                 actual as (
                     select 'finalStatus' as list, status as key, count(*)::float / sum(count(*)) over () as actual
                     from incidents group by status
                     union all
                     select 'categories', c.name, count(*)::float / sum(count(*)) over ()
                     from incidents i join categories c on c.id = i.category_id group by c.name
                     union all
                     select 'districts', district, count(*)::float / sum(count(*)) over ()
                     from volume_incident_districts group by district
                     union all
                     select 'locationSource', location_source, count(*)::float / sum(count(*)) over ()
                     from incidents group by location_source
                     union all
                     select 'priority', priority, count(*)::float / sum(count(*)) over ()
                     from incidents where priority is not null group by priority
                     union all
                     select 'duplicateStatus', status, count(*)::float / sum(count(*)) over ()
                     from duplicate_candidates group by status)
            select s.list || ':' || s.key as name, s.expected, coalesce(a.actual, 0) as actual
            from shares s left join actual a using (list, key)
            union all
            select 'weekdayShare', (distribution ->> 'weekdayShare')::float,
                   (select avg((extract(isodow from created_at at time zone 'UTC') < 6)::int) from incidents) from d
            union all
            select 'workingHoursShare', (distribution ->> 'workingHoursShare')::float,
                   (select avg((extract(hour from created_at at time zone 'UTC') between (distribution #>> '{workingHours,0}')::int
                                    and (distribution #>> '{workingHours,1}')::int - 1)::int) from incidents) from d
            union all
            select 'unreadShare', (distribution ->> 'unreadShare')::float,
                   (select avg((not read)::int) from notifications) from d
            union all
            select 'duplicateShare', (distribution ->> 'duplicateShare')::float,
                   (select count(*)::float from duplicate_candidates) / (select count(*) from incidents) from d
            union all
            select 'autoCloseShare', (distribution ->> 'autoCloseShare')::float,
                   (select avg((actor_id is null)::int) from status_changes where to_status = 'CLOSED') from d
            union all
            select 'reopenedShareOfResolved', (distribution ->> 'reopenedShareOfResolved')::float,
                   (select count(distinct incident_id)::float from status_changes where to_status = 'REOPENED')
                       / (select count(distinct incident_id) from status_changes where to_status = 'RESOLVED') from d
            union all
            select 'rejectedFromValidatedShare', (distribution ->> 'rejectedFromValidatedShare')::float,
                   (select avg((from_status = 'VALIDATED')::int) from status_changes where to_status = 'REJECTED') from d
            """;

    /** Cabecera Authorization de un usuario del perfil dev, con su inicio de sesión real. */
    String token(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, DEV_PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(body, "$.accessToken");
    }

    /** Una muestra de ids elegida con la semilla entre los que devuelve la consulta. */
    List<Long> sample(String sql, int size) {
        List<Long> ids = new ArrayList<>(jdbc.queryForList(sql, Long.class));
        Collections.shuffle(ids, new Random(SEED));
        assertThat(ids).hasSizeGreaterThanOrEqualTo(size);
        return ids.subList(0, size);
    }

    /** Ejecuta sql/verify.sql como volume.mjs y devuelve, por regla, cuántas filas la incumplen. */
    static Map<Integer, Integer> verify(String database) throws Exception {
        String dir = copySqlToContainer();
        String output = psql(database, "-At", "-f", dir + "/verify.sql").getStdout();
        return output.lines().filter(line -> !line.isBlank()).map(line -> line.split("\\|", -1))
                .collect(Collectors.toMap(fields -> Integer.parseInt(fields[0]), fields -> Integer.parseInt(fields[2])));
    }

    /** Ejecuta sql/restore.sql como restore.mjs, en la base postgres, y falla si no termina bien. */
    static void restoreSql(String work, String template) throws Exception {
        ExecResult result = runRestoreSql(work, template);
        assertThat(result.getExitCode()).as("restore: %s", result.getStderr()).isZero();
    }

    static ExecResult runRestoreSql(String work, String template) throws Exception {
        String dir = copySqlToContainer();
        String variables = "/volume-data/restore-variables.sql";
        POSTGRES.copyFileToContainer(Transferable.of("\\set work_db '%s'\n\\set template_db '%s'\n"
                .formatted(work, template)), variables);
        return POSTGRES.execInContainer("psql", "-X", "-q", "-v", "ON_ERROR_STOP=1", "-U", POSTGRES.getUsername(),
                "-d", "postgres", "-f", variables, "-f", dir + "/restore.sql");
    }

    /** Huella y recuentos de dataset_info, como los compara restore.mjs. */
    static String datasetInfo(JdbcTemplate db) {
        return db.queryForObject("select fingerprint || ' ' || table_counts::text from dataset_info", String.class);
    }

    static Map<String, Object> incident(JdbcTemplate db, Long id) {
        return db.queryForMap("select * from incidents where id = ?", id);
    }

    static String fingerprint(JdbcTemplate db) {
        return db.queryForObject("select fingerprint from dataset_info", String.class);
    }

    /** Recuentos por estado, categoría, mes y departamento (criterio 2). */
    static List<Map<String, Object>> summary(JdbcTemplate db) {
        return db.queryForList("""
                select 'status' as kind, status as key, count(*) as total from incidents group by status
                union all
                select 'category', category_id::text, count(*) from incidents group by category_id
                union all
                select 'month', to_char(created_at at time zone 'UTC', 'YYYY-MM'), count(*) from incidents group by 2
                union all
                select 'department', c.department_id::text, count(*)
                from incidents i join categories c on c.id = i.category_id group by c.department_id
                order by 1, 2""");
    }

    /** Estado, departamento e historial completo de las incidencias de la muestra, fila a fila. */
    static List<Map<String, Object>> sampleRows(JdbcTemplate db, List<Long> ids) {
        return db.queryForList("""
                select i.id, i.status, c.department_id, sc.from_status, sc.to_status, sc.actor_id, sc.reason,
                       sc.created_at
                from incidents i
                         join categories c on c.id = i.category_id
                         left join status_changes sc on sc.incident_id = i.id
                where i.id = any (?)
                order by i.id, sc.created_at, sc.id""", (Object) ids.toArray(Long[]::new));
    }

    // ---------------------------------------------------------------- generación, como volume.mjs

    /**
     * Crea la base, aplica las migraciones y los usuarios del perfil dev, y ejecuta el SQL de la carga como
     * {@code volume.mjs}: 00-dataset-info.sql y después, en una sola sesión de psql, las variables y los ficheros
     * numerados en orden.
     */
    static void generate(String database, int size, int seed) throws Exception {
        psql("postgres", "-c", "create database " + database);
        Flyway.configure()
                .dataSource(jdbcUrl(database), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration", "classpath:db/seed")
                .outOfOrder(true)
                .load()
                .migrate();
        String dir = copySqlToContainer();
        psql(database, "-f", dir + "/00-dataset-info.sql");
        String variables = "/volume-data/variables-" + database + ".sql";
        POSTGRES.copyFileToContainer(Transferable.of(setVariables(size, seed)), variables);
        List<String> args = new ArrayList<>(List.of("-f", variables));
        for (String file : dataFiles()) {
            args.addAll(List.of("-f", dir + "/" + file));
        }
        psql(database, args.toArray(String[]::new));
    }

    /** Las variables de psql de la carga; el reparto, el bloque JSON de distribution.mjs en una sola línea. */
    static String setVariables(int size, int seed) throws IOException {
        return "\\set seed '%d'\n\\set size '%d'\n\\set reference_date '%s'\n\\set distribution '%s'\n"
                .formatted(seed, size, REFERENCE_DATE, distributionJson().replace("\\", "\\\\").replace("'", "\\'"));
    }

    /** El bloque JSON entre las marcas de distribution.mjs, sin saltos de línea. */
    static String distributionJson() throws IOException {
        String source = Files.readString(SCRIPT_DIR.resolve("lib/distribution.mjs"), StandardCharsets.UTF_8);
        String block = source.substring(source.indexOf("/* distribution:begin */"), source.indexOf("/* distribution:end */"));
        return block.substring(block.indexOf('{')).replaceAll("\\s*\\R\\s*", " ").trim();
    }

    /** Los ficheros numerados de sql/ salvo 00-dataset-info.sql, en orden (la regla de template.mjs). */
    static List<String> dataFiles() throws IOException {
        try (Stream<Path> files = Files.list(SCRIPT_DIR.resolve("sql"))) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.matches("\\d{2}-.+\\.sql") && !name.startsWith("00-"))
                    .sorted()
                    .toList();
        }
    }

    /** Copia los ficheros de sql/ al contenedor y devuelve la carpeta. */
    static String copySqlToContainer() throws IOException {
        String dir = "/volume-data/sql";
        try (Stream<Path> files = Files.list(SCRIPT_DIR.resolve("sql"))) {
            for (Path file : files.toList()) {
                POSTGRES.copyFileToContainer(MountableFile.forHostPath(file), dir + "/" + file.getFileName());
            }
        }
        return dir;
    }

    /** Ejecuta psql en el contenedor contra la base y falla con su salida de error si no termina bien. */
    static ExecResult psql(String database, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("psql", "-X", "-q", "-v", "ON_ERROR_STOP=1", "-U",
                POSTGRES.getUsername(), "-d", database));
        command.addAll(List.of(args));
        ExecResult result = POSTGRES.execInContainer(command.toArray(String[]::new));
        assertThat(result.getExitCode()).as("psql %s: %s", String.join(" ", args), result.getStderr()).isZero();
        return result;
    }

    static String jdbcUrl(String database) {
        return "jdbc:postgresql://%s:%d/%s".formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432), database);
    }

    static JdbcTemplate jdbcFor(String database) {
        return new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(database), POSTGRES.getUsername(),
                POSTGRES.getPassword()));
    }
}
