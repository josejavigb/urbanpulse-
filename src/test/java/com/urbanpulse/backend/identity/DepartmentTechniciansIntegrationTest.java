package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.auth.JwtTokenService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Los técnicos de un departamento con datos reales (spec identity/014, criterios 31, 32, 34 y 35). Cada test crea sus
 * usuarios y departamentos y los borra al terminar.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DepartmentTechniciansIntegrationTest {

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
        for (Long id : createdUsers) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Long id : createdDepartments) {
            jdbc.update("DELETE FROM departments WHERE id = ?", id);
        }
    }

    @Test
    void technicians_asOperatorOrAdmin_returnsTheTechniciansOfTheActiveDepartmentByName() throws Exception {
        // given: A activo y B de baja; Zoe está en los dos, Ana solo en A, Luis solo en B, y un operador con fila en A
        Long a = department(true);
        Long b = department(true);
        User zoe = user(Role.TECHNICIAN, "Zoe");
        User ana = user(Role.TECHNICIAN, "Ana");
        User luis = user(Role.TECHNICIAN, "Luis");
        User operatorInA = user(Role.OPERATOR, "Olga");
        member(zoe, a);
        member(zoe, b);
        member(ana, a);
        member(luis, b);
        member(operatorInA, a);
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", b);
        User operator = user(Role.OPERATOR, "Operador");
        User admin = user(Role.ADMIN, "Admin");

        // when / then: criterio 31, por nombre y sin el operador
        for (User reader : List.of(operator, admin)) {
            mvc.perform(as(reader, get("/api/v1/departments/{id}/technicians", a)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[*].fullName", contains("Ana", "Zoe")))
                    .andExpect(jsonPath("$[*].id", contains(ana.getId().intValue(), zoe.getId().intValue())))
                    .andExpect(jsonPath("$[0].email").doesNotExist());
        }

        // and: criterio 32, el departamento de baja da la lista vacía
        mvc.perform(as(operator, get("/api/v1/departments/{id}/technicians", b)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // and: criterio 34, leer no deja auditoría
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE actor_id IN (?, ?)", Integer.class,
                operator.getId(), admin.getId())).isZero();
    }

    @Test
    void technicians_ofADepartmentWithoutTechnicians_isEmpty() throws Exception {
        // when / then: criterio 32
        mvc.perform(as(user(Role.ADMIN, "Admin"), get("/api/v1/departments/{id}/technicians", department(true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void technicians_ofAnUnknownDepartment_returns404() throws Exception {
        // when / then: criterio 33
        mvc.perform(as(user(Role.OPERATOR, "Operador"), get("/api/v1/departments/{id}/technicians", 999_999_999L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
    }

    @Test
    void technicians_withoutTokenOrWithAnotherRole_returns401Or403() throws Exception {
        // given: criterio 34
        Long a = department(true);

        // when / then
        mvc.perform(get("/api/v1/departments/{id}/technicians", a))
                .andExpect(status().isUnauthorized());
        for (Role role : List.of(Role.CITIZEN, Role.TECHNICIAN, Role.AUDITOR)) {
            mvc.perform(as(user(role, "Sin permiso"), get("/api/v1/departments/{id}/technicians", a)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        // and: el 403 no revela si el departamento existe
        mvc.perform(as(user(Role.CITIZEN, "Sin permiso"), get("/api/v1/departments/{id}/technicians", 999_999_999L)))
                .andExpect(status().isForbidden());
    }

    private User user(Role role, String fullName) {
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                fullName, role, Instant.now()));
        createdUsers.add(user.getId());
        return user;
    }

    private Long department(boolean active) {
        Long id = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, ?) RETURNING id", Long.class,
                "Prueba " + UUID.randomUUID(), active);
        createdDepartments.add(id);
        return id;
    }

    private void member(User user, Long departmentId) {
        jdbc.update("INSERT INTO user_departments (user_id, department_id) VALUES (?, ?)", user.getId(), departmentId);
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + tokenService.issue(user));
    }
}
