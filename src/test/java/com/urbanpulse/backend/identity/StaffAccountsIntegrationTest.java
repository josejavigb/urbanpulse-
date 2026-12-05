package com.urbanpulse.backend.identity;

import static org.hamcrest.Matchers.contains;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Las cuentas de personal, de punta a punta (spec identity/012). Sin @Transactional, como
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

    private final List<Long> created = new ArrayList<>();

    @AfterEach
    void removeCreatedUsers() {
        for (Long id : created) {
            jdbc.update("DELETE FROM user_departments WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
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

    private User user(Role role) {
        // Cada usuario un milisegundo después del anterior, para que el orden por fecha de alta sea estable
        User user = users.saveAndFlush(User.register("prueba-" + UUID.randomUUID() + "@ejemplo.es", "hash",
                "Persona de prueba", role, Instant.now().plusMillis(created.size())));
        created.add(user.getId());
        return user;
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + tokenService.issue(user))
                .contentType(MediaType.APPLICATION_JSON);
    }
}
