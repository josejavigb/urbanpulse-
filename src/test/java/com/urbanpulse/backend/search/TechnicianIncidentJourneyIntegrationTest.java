package com.urbanpulse.backend.search;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** RF08 y ficha: JWT, pertenencias, asignaciones y almacenamiento reales, sin dobles de autorización. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Tag("regression")
class TechnicianIncidentJourneyIntegrationTest {
    private static final String PASSWORD = "fixture-only-password";
    private static final String HASH = new BCryptPasswordEncoder().encode(PASSWORD);
    private static final Path STORAGE = temporaryStorage();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private long departmentA, departmentB, category, technicianA, technicianB;
    private String operator, citizen, tokenA, tokenB;
    private final List<Long> users = new ArrayList<>();
    private final List<Long> departments = new ArrayList<>();
    private final List<Long> incidents = new ArrayList<>();
    private final List<Long> teams = new ArrayList<>();

    @AfterEach
    void removeOwnFixtures() throws java.io.IOException {
        // Este contexto tiene BD y almacenamiento propios; esperar los consumidores antes de retirar sus filas.
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("select count(*) from event_publication", Long.class)).isZero());
        var sql = new NamedParameterJdbcTemplate(jdbc);
        if (!incidents.isEmpty()) {
            var ids = Map.of("ids", incidents);
            sql.update("delete from duplicate_candidates where original_incident_id in (:ids) or duplicate_incident_id in (:ids)", ids);
            for (String table : List.of("notifications", "assignments", "comments",
                    "attachments", "external_observations", "urban_contexts", "reports")) {
                sql.update("delete from " + table + " where incident_id in (:ids)", ids);
            }
            // audit_logs, status_changes y priority_changes son append-only: conservar sus registros y sus triggers
            // también en los tests.
            sql.update("delete from incidents where id in (:ids)", ids);
        }
        if (!teams.isEmpty()) {
            sql.update("delete from team_members where team_id in (:ids)", Map.of("ids", teams));
            sql.update("delete from teams where id in (:ids)", Map.of("ids", teams));
        }
        if (!users.isEmpty()) {
            sql.update("delete from user_departments where user_id in (:ids)", Map.of("ids", users));
            sql.update("delete from users where id in (:ids)", Map.of("ids", users));
        }
        if (category != 0) jdbc.update("delete from categories where id = ?", category);
        if (!departments.isEmpty()) sql.update("delete from departments where id in (:ids)", Map.of("ids", departments));
        try (var paths = Files.walk(STORAGE)) {
            for (Path path : paths.filter(p -> !p.equals(STORAGE)).sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("urbanpulse.storage.path", () -> STORAGE.toString());
    }

    @AfterAll
    static void removeStorage() throws java.io.IOException {
        try (var paths = Files.walk(STORAGE)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @BeforeEach
    void fixtures() throws Exception {
        departmentA = department();
        departmentB = department();
        category = jdbc.queryForObject("insert into categories(name, active, department_id) values (?, true, ?) returning id",
                Long.class, "Prueba mapa " + UUID.randomUUID(), departmentA);
        operator = login(user("OPERATOR"));
        citizen = login(user("CITIZEN"));
        technicianA = user("TECHNICIAN");
        technicianB = user("TECHNICIAN");
        jdbc.update("insert into user_departments(user_id, department_id) values (?, ?)", technicianA, departmentA);
        jdbc.update("insert into user_departments(user_id, department_id) values (?, ?)", technicianB, departmentB);
        tokenA = login(technicianA);
        tokenB = login(technicianB);
    }

    @Test
    void map_filtersRealAssignmentsBeforeLimitAndTruncation_andReassignmentUsesTheSameTokens() throws Exception {
        long first = incident();
        long second = incident();
        long foreign = incident();
        assign(first, departmentA, technicianA, null);
        assign(second, departmentA, technicianA, null);
        assign(foreign, departmentB, technicianB, null);
        jdbc.update("update incidents set priority = 'URGENT' where id = ?", foreign);
        map(tokenA).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.truncated").value(true));
        map(tokenB).andExpect(jsonPath("$.items[0].id").value(foreign)).andExpect(jsonPath("$.truncated").value(false));
        assign(second, departmentB, technicianB, null);
        map(tokenA).andExpect(jsonPath("$.items[0].id").value(first)).andExpect(jsonPath("$.truncated").value(false));
        assign(first, departmentB, technicianB, null);
        map(tokenA).andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.truncated").value(false));
        deniedReads(first, tokenA);
    }

    @Test
    void individualAssignment_controlsCommentsFilesDownloadsAndHistory_withImmediateRevocation() throws Exception {
        long id = incident();
        assign(id, departmentA, technicianA, null);
        deniedReads(id, tokenB);
        comment(id, tokenB).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
        upload(id, tokenB).andExpect(status().isNotFound());
        assertThat(attachmentCount(id)).isZero();
        assertThat(fileCount()).isZero();
        comment(id, tokenA).andExpect(status().isCreated());
        var result = upload(id, tokenA).andExpect(status().isCreated()).andReturn();
        Number attachment = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        String download = "/api/v1/attachments/" + attachment.longValue() + "/content";
        request(get(download), tokenA).andExpect(status().isOk());
        request(get(download), tokenB).andExpect(status().isNotFound());
        allowedReads(id, tokenA);
        assign(id, departmentB, technicianB, null);
        deniedReads(id, tokenA);
        request(get(download), tokenA).andExpect(status().isNotFound());
        request(get(download), tokenB).andExpect(status().isOk());
        upload(id, tokenA).andExpect(status().isNotFound());
        assertThat(attachmentCount(id)).isEqualTo(1);
        assertThat(fileCount()).isEqualTo(1);
        allowedReads(id, tokenB);
    }

    @Test
    void teamMembershipAndStarter_controlContributions_andDepartmentRemovalRevokesTheExistingSession() throws Exception {
        long filesBefore = fileCount();
        jdbc.update("insert into user_departments(user_id, department_id) values (?, ?)", technicianB, departmentA);
        long team = jdbc.queryForObject("insert into teams(department_id, name) values (?, ?) returning id",
                Long.class, departmentA, "Brigada " + UUID.randomUUID());
        teams.add(team);
        jdbc.update("insert into team_members(team_id, user_id) values (?, ?), (?, ?)", team, technicianA, team, technicianB);
        long id = incident();
        assign(id, departmentA, null, team);
        comment(id, tokenA).andExpect(status().isCreated());
        jdbc.update("delete from team_members where team_id = ? and user_id = ?", team, technicianA);
        comment(id, tokenA).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        upload(id, tokenA).andExpect(status().isForbidden());
        assertThat(attachmentCount(id)).isZero();
        assertThat(fileCount()).isEqualTo(filesBefore);
        allowedReads(id, tokenA);
        request(post("/api/v1/incidents/" + id + ":start"), tokenB).andExpect(status().isOk());
        jdbc.update("insert into team_members(team_id, user_id) values (?, ?)", team, technicianA);
        comment(id, tokenA).andExpect(status().isForbidden());
        comment(id, tokenB).andExpect(status().isCreated());
        jdbc.update("delete from user_departments where user_id = ? and department_id = ?", technicianB, departmentA);
        deniedReads(id, tokenB);
        comment(id, tokenB).andExpect(status().isNotFound());
        map(tokenB).andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.truncated").value(false));
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments(name) values (?) returning id", Long.class,
                "Ámbito " + UUID.randomUUID());
        departments.add(id);
        return id;
    }

    private long user(String role) {
        long id = jdbc.queryForObject("insert into users(email, password_hash, full_name, role, created_at) values (?, ?, ?, ?, now()) returning id",
                Long.class, UUID.randomUUID() + "@test.urbanpulse.dev", HASH, "Persona de prueba", role);
        users.add(id);
        return id;
    }

    private String login(long user) throws Exception {
        String email = jdbc.queryForObject("select email from users where id = ?", String.class, user);
        var result = mvc.perform(jsonPost("/api/v1/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private long incident() throws Exception {
        var result = request(jsonPost("/api/v1/incidents",
                "{\"title\":\"Farola de prueba\",\"categoryId\":" + category
                        + ",\"latitude\":36.7213,\"longitude\":-4.4214,\"locationSource\":\"MAP\"}"), citizen)
                .andExpect(status().isCreated()).andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        incidents.add(id.longValue());
        request(jsonPost("/api/v1/incidents/" + id + ":validate", "{\"reason\":\"Comprobada\"}"), operator)
                .andExpect(status().isOk());
        return id.longValue();
    }

    private void assign(long id, long department, Long technician, Long team) throws Exception {
        request(jsonPost("/api/v1/incidents/" + id + ":assign",
                "{\"departmentId\":" + department + ",\"technicianId\":" + technician
                        + ",\"teamId\":" + team + ",\"reason\":\"Reparto de prueba\"}"), operator)
                .andExpect(status().isOk());
    }

    private ResultActions map(String token) throws Exception {
        var query = get("/api/v1/search/map-incidents");
        query.param("minLatitude", "36.70");
        query.param("maxLatitude", "36.75");
        query.param("minLongitude", "-4.45");
        query.param("maxLongitude", "-4.40");
        query.param("categoryId", Long.toString(category));
        query.param("limit", "1");
        return request(query, token).andExpect(status().isOk());
    }

    private ResultActions comment(long id, String token) throws Exception {
        return request(jsonPost("/api/v1/incidents/" + id + "/comments", "{\"body\":\"Visita de prueba\"}"), token);
    }

    private ResultActions upload(long id, String token) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        var upload = multipart("/api/v1/incidents/" + id + "/attachments");
        upload.file(new MockMultipartFile("file", "fixture.png", "image/png", bytes.toByteArray()));
        upload.header("Idempotency-Key", UUID.randomUUID().toString());
        upload.header("Authorization", "Bearer " + token);
        return mvc.perform(upload);
    }

    private void allowedReads(long id, String token) throws Exception {
        for (String suffix : new String[] {"", "/comments", "/attachments", "/status-changes", "/assignments", "/priority-changes"}) {
            request(get("/api/v1/incidents/" + id + suffix), token).andExpect(status().isOk());
        }
        deniedSuggestion(id, token);
    }

    private void deniedReads(long id, String token) throws Exception {
        for (String suffix : new String[] {"", "/comments", "/attachments", "/status-changes", "/assignments", "/priority-changes"}) {
            request(get("/api/v1/incidents/" + id + suffix), token).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
        }
        deniedSuggestion(id, token);
    }

    // El técnico no consulta la sugerencia de ninguna incidencia, suya o no (spec lifecycle/023)
    private void deniedSuggestion(long id, String token) throws Exception {
        request(get("/api/v1/incidents/" + id + "/priority-suggestion"), token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private ResultActions request(MockHttpServletRequestBuilder request, String token) throws Exception {
        request.header("Authorization", "Bearer " + token);
        return mvc.perform(request);
    }

    private MockHttpServletRequestBuilder jsonPost(String url, String json) {
        var request = post(url);
        request.contentType(MediaType.APPLICATION_JSON);
        request.content(json);
        return request;
    }

    private int attachmentCount(long id) {
        return jdbc.queryForObject("select count(*) from attachments where incident_id = ?", Integer.class, id);
    }

    private long fileCount() throws java.io.IOException {
        try (var paths = Files.walk(STORAGE)) { return paths.filter(Files::isRegularFile).count(); }
    }

    private static Path temporaryStorage() {
        try { return Files.createTempDirectory("urbanpulse-access-"); }
        catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
}
