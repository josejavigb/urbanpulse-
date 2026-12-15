package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.time.Instant;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class IncidentMapAuthenticatedHttpTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Value("${urbanpulse.jwt.secret}") private String secret;

    @ParameterizedTest @ValueSource(strings = {"OPERATOR", "ADMIN"})
    void search_eachStaffRole_canReadPointWithoutUrbanContext(String role) throws Exception {
        long id = insert("CLOSED", "HIGH");
        mvc.perform(request().header("Authorization", "Bearer " + token(role, Instant.now())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].normalizedAddress").value("Dirección de prueba"))
                .andExpect(jsonPath("$.truncated").value(false));
    }

    @Test void search_missingInvalidAndExpiredToken_returnsCommon401Codes() throws Exception {
        mvc.perform(request()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        for (String token : List.of("invalid", token("OPERATOR", Instant.now().minusSeconds(7200)))) {
            mvc.perform(request().header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"CITIZEN", "AUDITOR"})
    void search_roleWithoutMapAccess_isForbidden(String role) throws Exception {
        insert("VALIDATED", "HIGH");
        mvc.perform(request().header("Authorization", "Bearer " + token(role, Instant.now())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.items").doesNotExist());
    }

    @Test void search_technician_returns200WithoutPointsOutsideItsScope() throws Exception {
        // Un punto sin asignación no lo ve ningún técnico (spec incidents/011); el ámbito lo aplica findForMap
        insert("VALIDATED", "HIGH");
        mvc.perform(request().header("Authorization", "Bearer " + token("TECHNICIAN", Instant.now())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.truncated").value(false));
    }

    @Test void search_combinedFilters_returnsTruncationWithoutCursor() throws Exception {
        insert("VALIDATED", "HIGH");
        insert("VALIDATED", "HIGH");
        insert("REPORTED", "URGENT");
        mvc.perform(request().header("Authorization", "Bearer " + token("OPERATOR", Instant.now()))
                        .param("statuses", "VALIDATED").param("priority", "HIGH").param("limit", "1")
                        .param("createdFrom", "2026-11-10").param("createdTo", "2026-11-10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].status").value("VALIDATED"))
                .andExpect(jsonPath("$.truncated").value(true)).andExpect(jsonPath("$.nextPageToken").doesNotExist());
    }

    @Test void search_confirmedDuplicate_isHiddenButPendingAndRejectedStay() throws Exception {
        long original = insert("VALIDATED", "HIGH");
        long confirmed = insert("VALIDATED", "HIGH");
        long pending = insert("VALIDATED", "HIGH");
        long rejected = insert("VALIDATED", "HIGH");
        candidate(original, confirmed, "CONFIRMED");
        candidate(original, pending, "PENDING");
        candidate(original, rejected, "REJECTED");
        mvc.perform(request().header("Authorization", "Bearer " + token("OPERATOR", Instant.now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(org.hamcrest.Matchers.containsInAnyOrder(
                        (int) original, (int) pending, (int) rejected)))
                .andExpect(jsonPath("$.truncated").value(false));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void search_confirmedDuplicates_doNotConsumeLimitOrCauseTruncation(boolean hasVisiblePoint) throws Exception {
        long original = insert("VALIDATED", "HIGH");
        jdbc.update("update incidents set longitude = -4.5 where id = ?", original);
        for (int i = 0; i < 3; i++) {
            candidate(original, insert("VALIDATED", "URGENT"), "CONFIRMED");
        }
        Long visible = hasVisiblePoint ? insert("VALIDATED", "LOW") : null;
        var result = mvc.perform(request().param("limit", "1")
                        .header("Authorization", "Bearer " + token("OPERATOR", Instant.now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(hasVisiblePoint ? 1 : 0))
                .andExpect(jsonPath("$.truncated").value(false));
        if (hasVisiblePoint) result.andExpect(jsonPath("$.items[0].id").value(visible));
    }

    private void candidate(long original, long duplicate, String status) {
        jdbc.update("""
                insert into duplicate_candidates (id,original_incident_id,duplicate_incident_id,similarity_score,
                                                  status,created_at)
                values (gen_random_uuid(),?,?,0.9,?,now())""", original, duplicate, status);
    }

    private MockHttpServletRequestBuilder request() {
        return get("/api/v1/search/map-incidents").param("minLatitude", "36.8").param("maxLatitude", "37.3")
                .param("minLongitude", "-4.2").param("maxLongitude", "-3.7");
    }

    private long insert(String status, String priority) {
        return jdbc.queryForObject("""
                insert into incidents (reporter_id,title,category_id,latitude,longitude,location_source,
                                       status,priority,created_at,updated_at,normalized_address)
                values (980002,'Punto HTTP',980002,36.9,-4.1,'MAP',?,?,
                        '2026-11-10T09:30:00Z','2026-11-10T09:30:00Z','Dirección de prueba') returning id
                """, Long.class, status, priority);
    }

    private String token(String role, Instant issuedAt) {
        return Jwts.builder().subject("980002").claim("roles", List.of(role)).issuedAt(Date.from(issuedAt))
                .expiration(Date.from(issuedAt.plusSeconds(3600)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }
}
