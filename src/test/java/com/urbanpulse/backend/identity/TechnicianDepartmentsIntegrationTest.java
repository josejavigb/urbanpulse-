package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.jdbc.core.JdbcTemplate;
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

    private final List<Long> created = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @AfterEach
    void removeCreatedUsers() {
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
