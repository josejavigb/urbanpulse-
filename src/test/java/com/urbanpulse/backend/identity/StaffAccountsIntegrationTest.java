package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Las cuentas de personal, de punta a punta (spec identity/012). Los usuarios que crea el alta también se borran. Sin @Transactional, como
 * TechnicianDepartmentsIntegrationTest: cada test crea sus usuarios, los más recientes de la base de datos, y al
 * terminar los borra con sus pertenencias (las filas de auditoría no se pueden borrar, y no molestan).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StaffAccountsIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private UserRepository users;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserDirectory directory;

    private final List<Long> created = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @AfterEach
    void removeCreatedUsers() {
        for (Long id : created) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
        for (Long id : createdDepartments) {
            jdbc.update("DELETE FROM departments WHERE id = ?", id);
        }
    }

    @Test
    void findStaff_withoutRole_listsOperatorsTechniciansAndAdminsButNeverCitizens() throws Exception {
        // given: el ciudadano es el más reciente, así que saldría el primero si se colara (criterio 10)
        User operator = user(Role.OPERATOR);
        User technician = user(Role.TECHNICIAN);
        User admin = user(Role.ADMIN);
        user(Role.CITIZEN);

        // when / then
        mvc.perform(as(admin, get("/api/v1/users").param("pageSize", "3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(admin.getId().intValue(),
                        technician.getId().intValue(), operator.getId().intValue())))
                .andExpect(jsonPath("$.items[*].role", contains("ADMIN", "TECHNICIAN", "OPERATOR")));
    }

    @Test
    void findStaff_withARole_listsOnlyThatRole() throws Exception {
        // given: criterio 11
        User operator = user(Role.OPERATOR);
        user(Role.TECHNICIAN);
        User admin = user(Role.ADMIN);

        // when / then
        mvc.perform(as(admin, get("/api/v1/users").param("role", "OPERATOR").param("pageSize", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(operator.getId().intValue())));
        mvc.perform(as(admin, get("/api/v1/users").param("role", "CITIZEN")))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void createStaffUser_asAdmin_createsATechnicianWhoCanLogInWithTheirDepartments() throws Exception {
        // given: criterios 2, 3 y 4
        User admin = user(Role.ADMIN);
        Long movilidad = department("Movilidad");
        Long alumbrado = department("Alumbrado público");
        String email = "nueva-" + UUID.randomUUID() + "@ejemplo.es";

        // when: el ADMIN la da de alta
        String body = mvc.perform(as(admin, post("/api/v1/users")).content("""
                        {"fullName": "Técnica nueva", "email": "%s", "password": "contrasena-inicial",
                         "role": "TECHNICIAN", "departmentIds": [%d, %d]}""".formatted(email.toUpperCase(),
                        movilidad, alumbrado)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.departments[*].name", contains("Alumbrado público", "Movilidad")))
                .andReturn().getResponse().getContentAsString();
        Long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        created.add(id);

        // then: entra con su contraseña inicial y ve su rol y sus departamentos
        String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"contrasena-inicial\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(login, "$.accessToken");
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.departments[*].name", contains("Alumbrado público", "Movilidad")));

        // and: la fachada los devuelve, el Location responde y el alta queda auditada
        assertThat(directory.departmentIdsOf(id)).containsExactlyInAnyOrder(movilidad, alumbrado);
        mvc.perform(as(admin, get("/api/v1/users/{id}", id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TECHNICIAN"));
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE action = 'USER_CREATED' AND resource_type = 'USER' AND resource_id = ? AND actor_id = ?""",
                Integer.class, id, admin.getId()) == 1);
    }

    @Test
    void createStaffUser_asAdmin_createsAnAuditorWhoCanLogInWithoutDepartments() throws Exception {
        // given: spec identity/013, criterio 8
        User admin = user(Role.ADMIN);
        String email = "auditora-" + UUID.randomUUID() + "@ejemplo.es";

        // when
        String body = mvc.perform(as(admin, post("/api/v1/users")).content("""
                        {"fullName": "Auditora nueva", "email": "%s", "password": "contrasena-inicial",
                         "role": "AUDITOR"}""".formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.role").value("AUDITOR"))
                .andExpect(jsonPath("$.departments").isEmpty())
                .andReturn().getResponse().getContentAsString();
        Long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        created.add(id);

        // then: entra como AUDITOR y el alta queda auditada con el rol
        String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"contrasena-inicial\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + JsonPath.read(login, "$.accessToken")))
                .andExpect(jsonPath("$.role").value("AUDITOR"));
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE action = 'USER_CREATED' AND resource_id = ? AND detail LIKE '%AUDITOR%'""", Integer.class, id) == 1);
    }

    @Test
    void createStaffUser_anAuditorWithDepartments_returns422AndCreatesNothing() throws Exception {
        // given: spec identity/013, criterio 9
        User admin = user(Role.ADMIN);
        String email = "auditora-" + UUID.randomUUID() + "@ejemplo.es";

        // when / then
        mvc.perform(as(admin, post("/api/v1/users")).content("""
                        {"fullName": "Auditora", "email": "%s", "password": "contrasena-inicial",
                         "role": "AUDITOR", "departmentIds": [%d]}""".formatted(email, department("Movilidad"))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("USER_NOT_TECHNICIAN"));
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void findStaff_includesAuditorsAndFiltersByThem() throws Exception {
        // given: spec identity/013, criterio 10
        User operator = user(Role.OPERATOR);
        User auditor = user(Role.AUDITOR);
        User admin = user(Role.ADMIN);

        // when / then
        mvc.perform(as(admin, get("/api/v1/users").param("pageSize", "3")))
                .andExpect(jsonPath("$.items[*].id", contains(admin.getId().intValue(), auditor.getId().intValue(),
                        operator.getId().intValue())))
                .andExpect(jsonPath("$.items[*].role", contains("ADMIN", "AUDITOR", "OPERATOR")));
        mvc.perform(as(admin, get("/api/v1/users").param("role", "AUDITOR").param("pageSize", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains(auditor.getId().intValue())));
    }

    @Test
    void createStaffUser_withAnEmailInUseInAnotherCase_returns409() throws Exception {
        // given: criterio 5
        User admin = user(Role.ADMIN);
        User existing = user(Role.CITIZEN);

        // when / then
        mvc.perform(as(admin, post("/api/v1/users")).content("""
                        {"fullName": "Otra", "email": " %s ", "password": "contrasena-inicial", "role": "OPERATOR"}"""
                        .formatted(existing.getEmail().toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void createStaffUser_withAnInactiveDepartment_createsNothing() throws Exception {
        // given: criterio 7
        User admin = user(Role.ADMIN);
        Long inactive = jdbc.queryForObject("INSERT INTO departments (name, active) VALUES (?, false) RETURNING id",
                Long.class, "Prueba " + UUID.randomUUID());
        createdDepartments.add(inactive);
        String email = "nadie-" + UUID.randomUUID() + "@ejemplo.es";

        // when / then
        mvc.perform(as(admin, post("/api/v1/users")).content("""
                        {"fullName": "Nadie", "email": "%s", "password": "contrasena-inicial",
                         "role": "TECHNICIAN", "departmentIds": [%d]}""".formatted(email, inactive)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void createStaffUser_asOperator_returns403AndCreatesNothing() throws Exception {
        // given: criterio 9
        String email = "nadie-" + UUID.randomUUID() + "@ejemplo.es";

        // when / then
        mvc.perform(as(user(Role.OPERATOR), post("/api/v1/users")).content("""
                        {"fullName": "Nadie", "email": "%s", "password": "contrasena-inicial", "role": "OPERATOR"}"""
                        .formatted(email)))
                .andExpect(status().isForbidden());
        assertThat(users.findByEmail(email)).isEmpty();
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
