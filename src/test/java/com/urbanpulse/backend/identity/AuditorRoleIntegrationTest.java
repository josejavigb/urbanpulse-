package com.urbanpulse.backend.identity;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * El auditor de punta a punta, con la aplicación entera y su token real (spec identity/013, criterios 1, 6 y 7).
 * Entra como cualquier usuario, solo lee la auditoría y recibe 403 en todo lo demás: administración en identity y las
 * acciones de personal de los otros módulos, sin que ninguno haya cambiado su código.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditorRoleIntegrationTest {

    private static final String PASSWORD = "contrasena-auditora";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenService tokenService;

    @Autowired
    private JdbcTemplate jdbc;

    private User auditor;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        auditor = userRepository.saveAndFlush(User.register("auditora-" + UUID.randomUUID() + "@ejemplo.es",
                passwordEncoder.encode(PASSWORD), "Lucía Auditora", Role.AUDITOR, Instant.now()));
        String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(auditor.getEmail(), PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = JsonPath.read(login, "$.accessToken");
    }

    @AfterEach
    void removeAuditor() {
        userRepository.deleteById(auditor.getId());
    }

    @Test
    void login_asAuditor_issuesATokenWithOnlyTheAuditorRole() throws Exception {
        // then: criterio 1, el claim roles del token y /me
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat((List<String>) JsonPath.read(payload, "$.roles")).containsExactly("AUDITOR");
        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("AUDITOR"));
        mvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("administration")
    void administration_asAuditor_isForbiddenAndChangesNothing(String name, MockHttpServletRequestBuilder request)
            throws Exception {
        // given: criterio 6
        long users = count("users");
        long categories = count("categories");
        long departments = count("departments");

        // when / then
        mvc.perform(asAuditor(request))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(count("users")).isEqualTo(users);
        assertThat(count("categories")).isEqualTo(categories);
        assertThat(count("departments")).isEqualTo(departments);
    }

    static Stream<Object[]> administration() {
        return Stream.of(
                new Object[] {"crear una categoría", json(post("/api/v1/categories"), "{\"name\": \"Auditada\", \"departmentId\": 1}")},
                new Object[] {"crear un departamento", json(post("/api/v1/departments"), "{\"name\": \"Auditado\"}")},
                new Object[] {"renombrar una categoría", json(patch("/api/v1/categories/1"), "{\"name\": \"Auditada\"}")},
                new Object[] {"renombrar un departamento", json(patch("/api/v1/departments/1"), "{\"name\": \"Auditado\"}")},
                new Object[] {"dar de baja una categoría", post("/api/v1/categories/1:deactivate")},
                new Object[] {"dar de baja un departamento", post("/api/v1/departments/1:deactivate")},
                new Object[] {"ver las categorías dadas de baja", get("/api/v1/categories").param("includeInactive", "true")},
                new Object[] {"fijar los departamentos de un técnico", json(put("/api/v1/users/1/departments"), "{\"departmentIds\": [1]}")},
                new Object[] {"dar de alta a una persona del personal", json(post("/api/v1/users"), """
                        {"fullName": "Nueva", "email": "nueva@ejemplo.es", "password": "contrasena-inicial", "role": "OPERATOR"}""")},
                new Object[] {"listar al personal", get("/api/v1/users")},
                new Object[] {"ver una cuenta del personal", get("/api/v1/users/1")},
                new Object[] {"ver los departamentos de un técnico", get("/api/v1/users/1/departments")});
    }

    @Test
    void staffActionsOfOtherModules_asAuditor_areForbidden() throws Exception {
        // given: criterio 7, una incidencia real de un ciudadano
        long incident = reportIncident();

        // when / then: lifecycle
        expectForbidden(json(post("/api/v1/incidents/{id}:validate", incident), "{\"reason\": \"Comprobada\"}"));
        expectForbidden(json(post("/api/v1/incidents/{id}:assign", incident), "{\"departmentId\": 1, \"reason\": \"Suya\"}"));
        expectForbidden(json(post("/api/v1/incidents/{id}:set-priority", incident), "{\"priority\": \"HIGH\", \"reason\": \"Urgente\"}"));
        // search: la bandeja del personal y el mapa
        expectForbidden(get("/api/v1/search/incidents"));
        expectForbidden(get("/api/v1/search/map-incidents").param("minLatitude", "36.70").param("maxLatitude", "36.74")
                .param("minLongitude", "-4.45").param("maxLongitude", "-4.40"));
        // urbancontext: el activo urbano que elige el operador
        expectForbidden(json(post("/api/v1/incidents/{id}/urban-context:select-asset", incident),
                "{\"externalId\": \"parada-1\", \"source\": \"BUS_STOPS\"}"));
    }

    private void expectForbidden(MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(asAuditor(request))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private long reportIncident() throws Exception {
        User citizen = User.register("vecina@ejemplo.es", "hash", "Vecina", Role.CITIZEN, Instant.now());
        ReflectionTestUtils.setField(citizen, "id", 913_001L);
        String body = mvc.perform(json(post("/api/v1/incidents"), """
                        {"title": "Farola apagada", "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP"}""")
                        .header("Authorization", "Bearer " + tokenService.issue(citizen)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private MockHttpServletRequestBuilder asAuditor(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }
}
