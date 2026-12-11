package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Con el perfil dev hay un usuario de ejemplo por rol, más el personal de la demo (spec identity/010), y todos inician
 * sesión con la contraseña documentada (spec identity/003, criterio 14). Este contexto tiene su propio PostgreSQL: los
 * demás tests no los ven.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DevSeedIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
            "ciudadano@urbanpulse.dev, CITIZEN",
            "operador@urbanpulse.dev, OPERATOR",
            "tecnico@urbanpulse.dev, TECHNICIAN",
            "admin@urbanpulse.dev, ADMIN",
            "auditor@urbanpulse.dev, AUDITOR", // spec identity/013, criterio 11
            // Personal de la demo (spec identity/010, criterio 7)
            "operador2@urbanpulse.dev, OPERATOR",
            "operador3@urbanpulse.dev, OPERATOR",
            "operador4@urbanpulse.dev, OPERATOR",
            "tecnico2@urbanpulse.dev, TECHNICIAN",
            "tecnico3@urbanpulse.dev, TECHNICIAN",
            "tecnico4@urbanpulse.dev, TECHNICIAN",
            "tecnico5@urbanpulse.dev, TECHNICIAN",
            "tecnico6@urbanpulse.dev, TECHNICIAN",
            "tecnico7@urbanpulse.dev, TECHNICIAN",
            "tecnico8@urbanpulse.dev, TECHNICIAN",
            "tecnico9@urbanpulse.dev, TECHNICIAN"})
    void devProfile_seedsOneUserPerRoleThatCanLogIn(String email, String role) throws Exception {
        // given
        Map<String, Object> row = jdbc.queryForMap("SELECT role FROM users WHERE email = ?", email);
        assertThat(row).containsEntry("role", role);

        // when / then
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"urbanpulse-dev\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void devProfile_auditorReadsTheAuditLog() throws Exception {
        // given: spec identity/013, criterio 11
        String login = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"auditor@urbanpulse.dev\",\"password\":\"urbanpulse-dev\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // when / then
        mvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + JsonPath.read(login, "$.accessToken")))
                .andExpect(status().isOk());
    }

    @Test
    @Tag("regression")
    void devProfile_leavesOnlySchemaMigrationsInFlywayHistory() throws Exception {
        // Si los usuarios de ejemplo fueran una migración con versión, quedarían en el historial de Flyway, y al
        // arrancar después sin dev, con alguna migración posterior, Flyway no arrancaría (revisión del PR #65)
        Set<String> schemaScripts = Arrays.stream(
                        new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql"))
                .map(Resource::getFilename)
                .collect(Collectors.toSet());

        // when
        List<String> applied = jdbc.queryForList(
                "SELECT script FROM flyway_schema_history WHERE version IS NOT NULL", String.class);

        // then
        assertThat(applied).isNotEmpty().allSatisfy(script -> assertThat(schemaScripts).contains(script));
    }

    @Test
    void devProfile_givesEveryTechnicianADepartmentAndEveryDepartmentATechnician() {
        // when / then: spec identity/011, criterio 15
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM users u
                WHERE u.email LIKE 'tecnico%@urbanpulse.dev'
                  AND NOT EXISTS (SELECT 1 FROM user_departments ud WHERE ud.user_id = u.id)""", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM departments d
                WHERE NOT EXISTS (SELECT 1 FROM user_departments ud WHERE ud.department_id = d.id)""", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM user_departments ud JOIN users u ON u.id = ud.user_id
                WHERE u.email = 'tecnico@urbanpulse.dev'""", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void devProfile_seedsTwoTeamsWhoseMembersAreTechniciansOfTheirDepartment() {
        // when: spec identity/014, criterio 36
        List<String> members = jdbc.queryForList("""
                SELECT t.name || ' (' || d.name || '): ' || u.email FROM teams t
                JOIN departments d ON d.id = t.department_id
                JOIN team_members tm ON tm.team_id = t.id
                JOIN users u ON u.id = tm.user_id
                WHERE t.name IN ('Brigada de alumbrado', 'Brigada de vía pública') AND t.active
                ORDER BY t.name, u.email""", String.class);

        // then
        assertThat(members).containsExactly(
                "Brigada de alumbrado (Alumbrado público): tecnico3@urbanpulse.dev",
                "Brigada de alumbrado (Alumbrado público): tecnico@urbanpulse.dev",
                "Brigada de vía pública (Vía pública): tecnico7@urbanpulse.dev",
                "Brigada de vía pública (Vía pública): tecnico@urbanpulse.dev");
        // and: cada miembro es técnico del departamento del equipo
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM team_members tm
                JOIN teams t ON t.id = tm.team_id
                JOIN users u ON u.id = tm.user_id
                WHERE u.role <> 'TECHNICIAN' OR NOT EXISTS (
                    SELECT 1 FROM user_departments ud WHERE ud.user_id = tm.user_id AND ud.department_id = t.department_id)""",
                Integer.class)).isZero();
    }

    @Test
    void devProfile_seedAgain_keepsTheAdminChangesToTheSampleTeams() {
        // given: el ADMIN renombra un equipo de ejemplo y le quita un miembro
        Long team = jdbc.queryForObject("SELECT id FROM teams WHERE name = 'Brigada de alumbrado'", Long.class);
        Long tecnico3 = jdbc.queryForObject("SELECT id FROM users WHERE email = 'tecnico3@urbanpulse.dev'", Long.class);
        jdbc.update("UPDATE teams SET name = 'Brigada norte' WHERE id = ?", team);
        jdbc.update("DELETE FROM team_members WHERE team_id = ? AND user_id = ?", team, tecnico3);
        try {
            // when: el seed se vuelve a aplicar, como en cada arranque
            new ResourceDatabasePopulator(new ClassPathResource("db/seed/afterMigrate.sql"))
                    .execute(jdbc.getDataSource());

            // then: ni vuelve el equipo con el nombre antiguo ni el miembro quitado
            assertThat(jdbc.queryForObject("SELECT count(*) FROM teams WHERE name = 'Brigada de alumbrado'",
                    Integer.class)).isZero();
            assertThat(jdbc.queryForList("SELECT user_id FROM team_members WHERE team_id = ?", Long.class, team))
                    .doesNotContain(tecnico3);
        } finally {
            jdbc.update("DELETE FROM team_members WHERE team_id IN (SELECT id FROM teams WHERE name = 'Brigada de"
                    + " alumbrado' AND id <> ?)", team);
            jdbc.update("DELETE FROM teams WHERE name = 'Brigada de alumbrado' AND id <> ?", team);
            jdbc.update("UPDATE teams SET name = 'Brigada de alumbrado' WHERE id = ?", team);
            jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?) ON CONFLICT DO NOTHING", team,
                    tecnico3);
        }
    }

    @Test
    void devProfile_seedTwice_duplicatesNothing() {
        // given
        Integer users = jdbc.queryForObject("SELECT count(*) FROM users", Integer.class);
        Integer memberships = jdbc.queryForObject("SELECT count(*) FROM user_departments", Integer.class);
        Integer teams = jdbc.queryForObject("SELECT count(*) FROM teams", Integer.class);
        Integer teamMembers = jdbc.queryForObject("SELECT count(*) FROM team_members", Integer.class);

        // when: spec identity/011, criterio 15, el seed se vuelve a aplicar (como en cada arranque)
        new ResourceDatabasePopulator(new ClassPathResource("db/seed/afterMigrate.sql"))
                .execute(jdbc.getDataSource());

        // then
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(users);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_departments", Integer.class))
                .isEqualTo(memberships);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Integer.class)).isEqualTo(teams);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_members", Integer.class)).isEqualTo(teamMembers);
    }
}
