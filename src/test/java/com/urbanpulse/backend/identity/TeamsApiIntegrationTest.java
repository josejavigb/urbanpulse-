package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Equipos de punta a punta con tokens reales (spec identity/014, criterios 18 a 21). Sin @Transactional: la auditoría
 * se guarda en un listener asíncrono después del commit. Cada test borra al terminar lo que crea, salvo las filas de
 * auditoría, que no se pueden borrar y no molestan.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TeamsApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private UserRepository users;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @AfterEach
    void removeCreatedData() {
        for (Long department : createdDepartments) {
            jdbc.update("DELETE FROM team_members WHERE team_id IN (SELECT id FROM teams WHERE department_id = ?)",
                    department);
            jdbc.update("DELETE FROM teams WHERE department_id = ?", department);
            jdbc.update("DELETE FROM user_departments WHERE department_id = ?", department);
        }
        for (Long id : createdUsers) {
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Long department : createdDepartments) {
            jdbc.update("DELETE FROM departments WHERE id = ?", department);
        }
    }

    @Test
    void admin_managesATeamFromEndToEndAndEachChangeLeavesOneAuditEntry() throws Exception {
        // given
        User admin = user(Role.ADMIN, "Admin");
        Long department = department();
        Long ana = technicianIn(department, "Ana");
        Long luis = technicianIn(department, "Luis");

        // when: crear (criterio 1)
        MockHttpServletResponse created = mvc.perform(as(admin, post("/api/v1/departments/{id}/teams", department))
                        .content("{\"name\": \"Brigada 1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.members", hasSize(0)))
                .andReturn().getResponse();
        Integer team = JsonPath.read(created.getContentAsString(), "$.id");
        assertThat(created.getHeader("Location")).endsWith("/api/v1/teams/" + team);

        // and: renombrar, fijar miembros, dar de baja y reactivar
        mvc.perform(as(admin, patch("/api/v1/teams/{id}", team)).content("{\"name\": \"Brigada norte\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brigada norte"));
        mvc.perform(as(admin, put("/api/v1/teams/{id}/members", team))
                        .content("{\"memberIds\": [" + luis + ", " + ana + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[*].fullName", contains("Ana", "Luis")));
        mvc.perform(as(admin, post("/api/v1/teams/{id}:deactivate", team)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.members", hasSize(2)));
        mvc.perform(as(admin, post("/api/v1/teams/{id}:activate", team)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.members", hasSize(2)));

        // and: lecturas, acciones que no cambian nada y fallos (criterios 18 y 21)
        mvc.perform(as(admin, get("/api/v1/teams/{id}", team))).andExpect(status().isOk());
        mvc.perform(as(admin, get("/api/v1/departments/{id}/teams", department))).andExpect(status().isOk());
        mvc.perform(as(admin, post("/api/v1/teams/{id}:activate", team))).andExpect(status().isOk());
        mvc.perform(as(admin, put("/api/v1/teams/{id}/members", team))
                        .content("{\"memberIds\": [" + ana + ", " + luis + "]}"))
                .andExpect(status().isOk());
        mvc.perform(as(admin, put("/api/v1/teams/{id}/members", team))
                        .content("{\"memberIds\": [" + admin.getId() + "]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_TEAM_MEMBER"));

        // then: criterio 20, una entrada por cada cambio real, con el ADMIN como actor
        await().atMost(Duration.ofSeconds(10)).until(() -> auditActionsOf(team.longValue()).size() == 5);
        assertThat(auditActionsOf(team.longValue())).containsExactly("TEAM_CREATED", "TEAM_UPDATED",
                "TEAM_MEMBERS_CHANGED", "TEAM_DEACTIVATED", "TEAM_ACTIVATED");
        assertThat(jdbc.queryForList("SELECT DISTINCT actor_id FROM audit_logs WHERE resource_type = 'TEAM' AND"
                + " resource_id = ?", Long.class, team.longValue())).containsExactly(admin.getId());
        // and: criterio 21. Las publicaciones se borran al completarse (spec shared/004), así que se comprueba que no
        // queda ninguna pendiente del equipo: las cinco entradas de arriba son todas las que se publicaron
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("SELECT count(*) FROM event_publication"
                + " WHERE event_type LIKE '%AuditableAction' AND serialized_event LIKE '%\"resourceType\":\"TEAM\"%'"
                + " AND serialized_event LIKE ?", Integer.class, "%\"resourceId\":" + team + ",%") == 0);
        assertThat(auditActionsOf(team.longValue())).hasSize(5);
    }

    @Test
    void operator_listsTheActiveTeamsButCannotManageThemOrSeeInactiveOnes() throws Exception {
        // given: un equipo activo y otro de baja
        User operator = user(Role.OPERATOR, "Operador");
        Long department = department();
        Long active = team(department, "Activo", true);
        Long inactive = team(department, "De baja", false);

        // when / then: criterio 13, solo los activos
        mvc.perform(as(operator, get("/api/v1/departments/{id}/teams", department)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains(active.intValue())));

        // and: criterios 15 y 19, todo lo demás es del ADMIN
        mvc.perform(as(operator, get("/api/v1/departments/{id}/teams", department).param("includeInactive", "true")))
                .andExpect(status().isForbidden());
        mvc.perform(as(operator, get("/api/v1/teams/{id}", inactive))).andExpect(status().isForbidden());
        mvc.perform(as(operator, post("/api/v1/departments/{id}/teams", department)).content("{\"name\": \"X\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(operator, patch("/api/v1/teams/{id}", active)).content("{\"name\": \"X\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(operator, post("/api/v1/teams/{id}:deactivate", active))).andExpect(status().isForbidden());
        mvc.perform(as(operator, put("/api/v1/teams/{id}/members", active)).content("{\"memberIds\": []}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void listing_withoutTokenOrAsCitizenTechnicianOrAuditor_returns401Or403() throws Exception {
        // given: criterio 19
        Long department = department();
        Long team = team(department, "Brigada", true);

        // when / then
        mvc.perform(get("/api/v1/departments/{id}/teams", department)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/teams/{id}", team)).andExpect(status().isUnauthorized());
        for (Role role : List.of(Role.CITIZEN, Role.TECHNICIAN, Role.AUDITOR)) {
            mvc.perform(as(user(role, "Sin permiso"), get("/api/v1/departments/{id}/teams", department)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    private List<String> auditActionsOf(Long team) {
        return jdbc.queryForList("SELECT action FROM audit_logs WHERE resource_type = 'TEAM' AND resource_id = ?"
                + " ORDER BY occurred_at, id", String.class, team);
    }

    private Long department() {
        Long id = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, true) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        createdDepartments.add(id);
        return id;
    }

    private Long team(Long department, String name, boolean active) {
        return jdbc.queryForObject("INSERT INTO teams (department_id, name, active) VALUES (?, ?, ?) RETURNING id",
                Long.class, department, name, active);
    }

    private Long technicianIn(Long department, String fullName) {
        Long id = user(Role.TECHNICIAN, fullName).getId();
        jdbc.update("INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", id, department);
        return id;
    }

    private User user(Role role, String fullName) {
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                fullName, role, Instant.now()));
        createdUsers.add(user.getId());
        return user;
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + tokenService.issue(user))
                .contentType(MediaType.APPLICATION_JSON);
    }
}
