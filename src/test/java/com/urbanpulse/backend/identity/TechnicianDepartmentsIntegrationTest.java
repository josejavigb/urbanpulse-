package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Departamentos de los técnicos, de punta a punta (spec identity/011, criterios 7, 8, 13 y 14). Sin @Transactional:
 * la auditoría se guarda en un listener asíncrono después del commit. Cada test crea sus propios usuarios y al
 * terminar los borra con sus pertenencias (las filas de auditoría no se pueden borrar, y no molestan).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TechnicianDepartmentsIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private UserRepository users;

    @Autowired
    private UserDirectory directory;

    @Autowired
    private JdbcTemplate jdbc;

    // Llama a los métodos reales; un test lo hace fallar después de sacar al técnico de los equipos (criterio 24)
    @MockitoSpyBean
    private UserDepartmentRepository userDepartments;

    private final List<Long> created = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @AfterEach
    void removeCreatedUsers() {
        for (Long id : createdDepartments) {
            jdbc.update("DELETE FROM team_members WHERE team_id IN (SELECT id FROM teams WHERE department_id = ?)", id);
            jdbc.update("DELETE FROM teams WHERE department_id = ?", id);
        }
        for (Long id : created) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Long id : createdDepartments) {
            jdbc.update("DELETE FROM user_departments WHERE department_id = ?", id);
            jdbc.update("DELETE FROM departments WHERE id = ?", id);
        }
    }

    @Test
    void setDepartments_asAdmin_replacesThemAndLeavesAnAuditEntry() throws Exception {
        // given
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long movilidad = department("Movilidad");
        Long alumbrado = department("Alumbrado público");

        // when: criterio 7
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + movilidad + ", " + alumbrado + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments[*].name", contains("Alumbrado público", "Movilidad")));

        // then: desde ese momento la fachada los devuelve, y el cambio se audita (criterio 8)
        assertThat(directory.departmentIdsOf(technician.getId())).containsExactlyInAnyOrder(movilidad, alumbrado);
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE action = 'USER_DEPARTMENTS_CHANGED' AND resource_type = 'USER' AND resource_id = ?
                  AND actor_id = ?""", Integer.class, technician.getId(), admin.getId()) == 1);

        // and: una lista vacía le quita todos
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": []}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments", hasSize(0)));
        assertThat(directory.departmentIdsOf(technician.getId())).isEmpty();
    }

    @Test
    @Tag("regression")
    void setDepartments_keepsTheMembershipsOfDeactivatedDepartments() throws Exception {
        // given: el técnico está en Movilidad y en un departamento que después se da de baja (Q-3)
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long movilidad = department("Movilidad");
        Long alumbrado = department("Alumbrado público");
        Long deactivated = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, true) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        createdDepartments.add(deactivated);
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + movilidad + ", " + deactivated + "]}"))
                .andExpect(status().isOk());
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", deactivated);

        // when: el ADMIN solo ve y envía los activos
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + alumbrado + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments[*].name", contains("Alumbrado público")));

        // then: al reactivarlo, vuelve a contar sin que el ADMIN haga nada
        jdbc.update("UPDATE departments SET active = true WHERE id = ?", deactivated);
        assertThat(directory.departmentIdsOf(technician.getId())).containsExactlyInAnyOrder(alumbrado, deactivated);
    }

    @Test
    void technicianDepartments_asAdmin_returnsTheCurrentActiveOnes() throws Exception {
        // given: criterio 17. Otro ADMIN le acaba de poner dos departamentos
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        mvc.perform(as(user(Role.ADMIN), put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + department("Vía pública") + ", "
                                + department("Aguas y saneamiento") + "]}"))
                .andExpect(status().isOk());

        // when / then
        mvc.perform(as(admin, get("/api/v1/users/{id}/departments", technician.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(technician.getId()))
                .andExpect(jsonPath("$.departments[*].name", contains("Aguas y saneamiento", "Vía pública")));
        mvc.perform(as(user(Role.OPERATOR), get("/api/v1/users/{id}/departments", technician.getId())))
                .andExpect(status().isForbidden());
    }

    @Test
    void me_asTechnician_returnsTheDepartmentsOrderedByName() throws Exception {
        // given: criterio 14
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + department("Vía pública") + ", "
                                + department("Aguas y saneamiento") + "]}"))
                .andExpect(status().isOk());

        // when / then
        mvc.perform(as(technician, get("/api/v1/users/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departments[*].name", contains("Aguas y saneamiento", "Vía pública")));
        mvc.perform(as(admin, get("/api/v1/users/me")))
                .andExpect(jsonPath("$.departments", hasSize(0)));
    }

    @Test
    void findTechnicians_asAdmin_pagesThroughTheNewestTechnicians() throws Exception {
        // given: tres técnicos recién creados, que son los más recientes, y un operador que no debe salir
        User admin = user(Role.ADMIN);
        User oldest = user(Role.TECHNICIAN);
        User middle = user(Role.TECHNICIAN);
        User newest = user(Role.TECHNICIAN);
        user(Role.OPERATOR);
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", newest.getId()))
                        .content("{\"departmentIds\": [" + department("Movilidad") + "]}"))
                .andExpect(status().isOk());

        // when: criterio 13, primera página de dos
        String body = mvc.perform(as(admin, get("/api/v1/users").param("role", "TECHNICIAN").param("pageSize", "2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(newest.getId()))
                .andExpect(jsonPath("$.items[0].departments[0].name").value("Movilidad"))
                .andExpect(jsonPath("$.items[1].id").value(middle.getId()))
                .andExpect(jsonPath("$.items[1].departments", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        String next = com.jayway.jsonpath.JsonPath.read(body, "$.nextPageToken");

        // then: la siguiente empieza por el siguiente técnico
        mvc.perform(as(admin, get("/api/v1/users").param("role", "TECHNICIAN").param("pageSize", "1")
                        .param("pageToken", next)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(oldest.getId()));
    }

    @Test
    void findTechnicians_asOperator_returns403() throws Exception {
        // when / then: criterio 13
        mvc.perform(as(user(Role.OPERATOR), get("/api/v1/users").param("role", "TECHNICIAN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void setDepartments_takesTheTechnicianOutOfTheTeamsOfTheDepartmentsHeLoses() throws Exception {
        // given: spec identity/014, criterio 22. T es de A y B, y de E1 (A, activo), E2 (A, de baja) y E3 (B)
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long a = newDepartment();
        Long b = newDepartment();
        joinDepartments(technician, a, b);
        Long e1 = team(a, true, technician);
        Long e2 = team(a, false, technician);
        Long e3 = team(b, true, technician);

        // when: el ADMIN le deja solo B
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + b + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(technician.getId()))
                .andExpect(jsonPath("$.departments", hasSize(1)));

        // then: sale de E1 y E2 y sigue en E3; criterio 23, la auditoría lo dice
        assertThat(teamsOf(technician)).containsExactly(e3);
        await().atMost(Duration.ofSeconds(10)).until(() -> !departmentChanges(technician).isEmpty());
        assertThat(departmentChanges(technician)).containsExactly("Departamentos: " + a + ", " + b + " → " + b
                + ". Sale de los equipos: " + e1 + ", " + e2);
    }

    @Test
    void setDepartments_whenSomethingFailsAfterLeavingTheTeams_rollsBackEverything() throws Exception {
        // given: criterio 24, guardar los departamentos nuevos falla después de sacarlo de los equipos de A
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long a = newDepartment();
        Long b = newDepartment();
        joinDepartments(technician, a);
        Long e1 = team(a, true, technician);
        Long e2 = team(a, false, technician);
        doThrow(new DataAccessResourceFailureException("base de datos caída")).when(userDepartments).saveAll(any());

        // when
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + b + "]}"))
                .andExpect(status().isInternalServerError());

        // then: sigue en A, en E1 y en E2, y no se audita nada
        assertThat(teamsOf(technician)).containsExactly(e1, e2);
        assertThat(directory.departmentIdsOf(technician.getId())).containsExactly(a);
        assertThat(departmentChanges(technician)).isEmpty();
    }

    @Test
    void setDepartments_keepsTheTeamsOfADeactivatedDepartmentAmongHisMemberships() throws Exception {
        // given: criterio 26, C está de baja y el ADMIN solo envía los activos
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long a = newDepartment();
        Long c = newDepartment();
        joinDepartments(technician, a, c);
        Long inC = team(c, true, technician);
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", c);

        // when: le quita A, el único activo
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": []}"))
                .andExpect(status().isOk());

        // then: el equipo de C no se toca
        assertThat(teamsOf(technician)).containsExactly(inC);
    }

    @Test
    void me_asTechnician_listsTheActiveTeamsAndStopsAfterLosingTheirDepartment() throws Exception {
        // given: spec identity/014, criterios 39, 41 y 42. T es de A y B; equipo activo y de baja en A
        User admin = user(Role.ADMIN);
        User technician = user(Role.TECHNICIAN);
        Long a = newDepartment();
        Long b = newDepartment();
        joinDepartments(technician, a, b);
        Long active = team(a, true, technician);
        team(a, false, technician);
        String before = mvc.perform(as(technician, get("/api/v1/users/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamIds", contains(active.intValue())))
                .andExpect(jsonPath("$.departments", hasSize(2)))
                .andReturn().getResponse().getContentAsString();

        // when: el ADMIN le quita A
        mvc.perform(as(admin, put("/api/v1/users/{id}/departments", technician.getId()))
                        .content("{\"departmentIds\": [" + b + "]}"))
                .andExpect(status().isOk());

        // then: el equipo deja de salir; el resto del perfil es el de siempre
        mvc.perform(as(technician, get("/api/v1/users/me")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teamIds", hasSize(0)))
                .andExpect(jsonPath("$.departments[*].id", contains(b.intValue())))
                .andExpect(jsonPath("$.id").value(technician.getId()))
                .andExpect(jsonPath("$.email").value(com.jayway.jsonpath.JsonPath.<String>read(before, "$.email")))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"));
    }

    private Long newDepartment() {
        Long id = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, true) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        createdDepartments.add(id);
        return id;
    }

    private void joinDepartments(User technician, Long... departmentIds) {
        for (Long departmentId : departmentIds) {
            jdbc.update("INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", technician.getId(),
                    departmentId);
        }
    }

    private Long team(Long departmentId, boolean active, User member) {
        Long id = jdbc.queryForObject("INSERT INTO teams (department_id, name, active) VALUES (?, ?, ?) RETURNING id",
                Long.class, departmentId, "Equipo " + UUID.randomUUID(), active);
        jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?)", id, member.getId());
        return id;
    }

    private List<Long> teamsOf(User user) {
        return jdbc.queryForList("SELECT team_id FROM team_members WHERE user_id = ? ORDER BY team_id", Long.class,
                user.getId());
    }

    private List<String> departmentChanges(User technician) {
        return jdbc.queryForList("""
                SELECT detail FROM audit_logs
                WHERE action = 'USER_DEPARTMENTS_CHANGED' AND resource_type = 'USER' AND resource_id = ?""",
                String.class, technician.getId());
    }

    private User user(Role role) {
        // Cada usuario un milisegundo después del anterior, para que el orden por fecha de alta sea estable
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                "Persona de prueba", role, Instant.now().plusMillis(created.size())));
        created.add(user.getId());
        return user;
    }

    private Long department(String name) {
        return jdbc.queryForObject("SELECT id FROM departments WHERE name = ?", Long.class, name);
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + tokenService.issue(user))
                .contentType(MediaType.APPLICATION_JSON);
    }
}
