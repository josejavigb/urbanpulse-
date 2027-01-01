package com.urbanpulse.backend.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestJwtKeys;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.MalagaDays;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Permisos y ámbito con el resultado de un operador ya guardado (spec search/015, criterios 9 a 14). Todo es real: los
 * tokens, los departamentos de identity y las asignaciones de lifecycle. Nada de lo que decide el ámbito se simula.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IndicatorsCacheScopeIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CacheManager cacheManager;

    private final List<Long> users = new ArrayList<>();
    private final List<Long> departments = new ArrayList<>();
    private String period;
    private long citizen;
    private long operator;
    private long departmentA;
    private long departmentB;
    private long technicianA;
    private long technicianB;
    private long incidentA;
    private String stored;

    @BeforeEach
    void anOperatorHasTheResultStored() throws Exception {
        LocalDate today = LocalDate.now(MalagaDays.ZONE);
        period = "createdFrom=" + today.minusDays(1) + "&createdTo=" + today.plusDays(1);
        citizen = user(Role.CITIZEN);
        operator = user(Role.OPERATOR);
        departmentA = department();
        departmentB = department();
        technicianA = technicianIn(departmentA);
        technicianB = technicianIn(departmentB);
        // dos incidencias en A y una en B
        incidentA = assignedIncident(departmentA);
        assignedIncident(departmentA);
        assignedIncident(departmentB);

        cache().invalidateAll();
        stored = indicators(operator, Role.OPERATOR, period);
        assertThat(incidents(stored)).isGreaterThanOrEqualTo(3);
        assertThat(cache().asMap()).hasSize(1);
    }

    @AfterEach
    void cleanUp() {
        users.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        departments.forEach(id -> jdbc.update("delete from departments where id = ?", id));
        users.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "AUDITOR"})
    void aRoleWithoutPermission_isForbiddenEvenIfTheResultIsStored(Role role) throws Exception {
        MockHttpServletResponse response = request(user(role), role, period);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
    }

    @Test
    void withoutAToken_is401EvenIfTheResultIsStored() throws Exception {
        assertThat(mvc.perform(get("/api/v1/search/indicators?" + period)).andReturn().getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    void anAdmin_getsTheResultStoredByAnOperator() throws Exception {
        CacheStats before = cache().stats();

        assertThat(indicators(user(Role.ADMIN), Role.ADMIN, period)).isEqualTo(stored);

        CacheStats stats = cache().stats().minus(before);
        assertThat(stats.hitCount()).isEqualTo(1);
        assertThat(stats.missCount()).isZero();
    }

    @Test
    void twoTechnicians_eachGetsOnlyTheirOwnAndNothingIsStored() throws Exception {
        CacheStats before = cache().stats();

        String first = indicators(technicianA, Role.TECHNICIAN, period);
        String second = indicators(technicianB, Role.TECHNICIAN, period);

        assertThat(incidents(first)).isEqualTo(2);
        assertThat(incidents(second)).isEqualTo(1);
        assertThat(JsonPath.<Boolean>read(first, "$.scope.departmentScoped")).isTrue();
        assertTheCacheWasNotUsedSince(before);
    }

    @Test
    void aTechnician_stopsCountingAnIncidentAsSoonAsItIsReassigned() throws Exception {
        assertThat(incidents(indicators(technicianA, Role.TECHNICIAN, period))).isEqualTo(2);

        assign(incidentA, departmentB);

        assertThat(incidents(indicators(technicianA, Role.TECHNICIAN, period))).isEqualTo(1);
        assertThat(incidents(indicators(technicianB, Role.TECHNICIAN, period))).isEqualTo(2);
    }

    @Test
    void anOperatorWithADepartment_isCalculatedEachTimeAndNotStored() throws Exception {
        CacheStats before = cache().stats();
        String filteredByB = period + "&departmentId=" + departmentB;
        assertThat(incidents(indicators(operator, Role.OPERATOR, filteredByB))).isEqualTo(1);

        assign(incidentA, departmentB);

        assertThat(incidents(indicators(operator, Role.OPERATOR, filteredByB))).isEqualTo(2);
        assertTheCacheWasNotUsedSince(before);
    }

    /** Ni lecturas ni escrituras: solo sigue el resultado del operador. */
    private void assertTheCacheWasNotUsedSince(CacheStats before) {
        assertThat(cache().stats().minus(before).requestCount()).isZero();
        assertThat(cache().asMap()).hasSize(1);
    }

    @SuppressWarnings("unchecked")
    private Cache<Object, Object> cache() {
        return (Cache<Object, Object>) cacheManager.getCache("indicators").getNativeCache();
    }

    private MockHttpServletResponse request(long userId, Role role, String query) throws Exception {
        return mvc.perform(get("/api/v1/search/indicators?" + query)
                .header(HttpHeaders.AUTHORIZATION, bearer(userId, role))).andReturn().getResponse();
    }

    private String indicators(long userId, Role role, String query) throws Exception {
        MockHttpServletResponse response = request(userId, role, query);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        return response.getContentAsString();
    }

    private static int incidents(String body) {
        return JsonPath.read(body, "$.totals.incidents");
    }

    private static String bearer(long userId, Role role) {
        return "Bearer " + Jwts.builder().subject(String.valueOf(userId)).claim("roles", List.of(role.name()))
                .issuedAt(Date.from(Instant.now())).expiration(Date.from(Instant.now().plus(Duration.ofHours(1))))
                .signWith(TestJwtKeys.privateKey(), Jwts.SIG.RS256).compact();
    }

    /** Creada, validada y asignada por HTTP. Vuelve cuando la tabla del panel ya la tiene. */
    private long assignedIncident(long departmentId) throws Exception {
        String created = send("/api/v1/incidents", citizen, Role.CITIZEN, """
                {"title":"Farola apagada","latitude":36.7196,"longitude":-4.4214,"locationSource":"MAP"}""", 201);
        long id = JsonPath.<Number>read(created, "$.id").longValue();
        send("/api/v1/incidents/" + id + ":validate", operator, Role.OPERATOR,
                "{\"reason\":\"Comprobada\",\"priority\":\"MEDIUM\"}", 200);
        assign(id, departmentId);
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject(
                "select count(*) from incident_facts where incident_id = ? and created_at is not null and status = 'ASSIGNED'",
                Integer.class, id) == 1);
        return id;
    }

    private void assign(long incidentId, long departmentId) throws Exception {
        send("/api/v1/incidents/" + incidentId + ":assign", operator, Role.OPERATOR,
                "{\"departmentId\":" + departmentId + ",\"reason\":\"Le corresponde\"}", 200);
    }

    private String send(String path, long userId, Role role, String json, int expectedStatus) throws Exception {
        MockHttpServletResponse response = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json)
                .header(HttpHeaders.AUTHORIZATION, bearer(userId, role))).andReturn().getResponse();
        assertThat(response.getStatus()).as(path + ": " + response.getContentAsString()).isEqualTo(expectedStatus);
        return response.getContentAsString();
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 015 " + UUID.randomUUID());
        departments.add(id);
        return id;
    }

    private long user(Role role) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Persona de prueba', ?, now()) returning id""", Long.class,
                "spec-015-" + UUID.randomUUID() + "@test.urbanpulse.dev", "x".repeat(60), role.name());
        users.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = user(Role.TECHNICIAN);
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        return id;
    }
}
