package com.urbanpulse.audit.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.urbanpulse.audit.AuditEventEnvelope;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

/** Quién puede leer cada ruta real de la auditoría. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditReadAccessIntegrationTest {

    // Una línea por ruta de lectura, con los parámetros que necesite para responder 200
    static Stream<String> routes() {
        return Stream.of(
                "/api/v1/audit-events",
                "/api/v1/audit-stats/activity?from=2026-12-01&to=2026-12-31",
                "/api/v1/audit-stats/reopened-rejected?from=2026-12-01&to=2026-12-31",
                "/api/v1/audit-stats/state-durations?from=2026-12-01&to=2026-12-31",
                "/api/v1/audit-stats/staff-activity?from=2026-12-01&to=2026-12-31");
    }

    static Stream<Arguments> routesByRole() {
        return routes().flatMap(route -> Stream.of(
                Arguments.of(route, "AUDITOR", 200),
                Arguments.of(route, "ADMIN", 200),
                Arguments.of(route, "CITIZEN", 403),
                Arguments.of(route, "OPERATOR", 403),
                Arguments.of(route, "TECHNICIAN", 403)));
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuditEventIngestion ingestion;

    @Autowired
    private CacheManager cacheManager;

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @MethodSource("routesByRole")
    void onlyAuditorAndAdminRead(String route, String role, int expected) throws Exception {
        mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(role)))
                .andExpect(status().is(expected));
    }

    @ParameterizedTest
    @MethodSource("routes")
    void withoutTokenGives401AlsoWithTheServiceKey(String route) throws Exception {
        mvc.perform(get(route).header("X-Service-Key", "test-service-key"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // Un periodo propio de cada test, para que ningún otro lo haya guardado ya
    private static String stateDurationsOf(int year) {
        return "/api/v1/audit-stats/state-durations?from=" + year + "-03-01&to=" + year + "-03-31";
    }

    private String read(String route, String role) throws Exception {
        return mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(role)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private CacheStats cacheStats() {
        return ((Cache<?, ?>) cacheManager.getCache("state-durations").getNativeCache()).stats();
    }

    // Un alta y su validación: un periodo en REPORTED de dos horas
    private void reported(int year) {
        UUID incident = UUID.randomUUID();
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), "INCIDENT_CREATED", 1,
                Instant.parse(year + "-03-05T10:00:00Z"), incident, null, Map.of()));
        ingestion.ingest(new AuditEventEnvelope(UUID.randomUUID(), "INCIDENT_VALIDATED", 1,
                Instant.parse(year + "-03-05T12:00:00Z"), incident, null,
                Map.of("fromStatus", "REPORTED", "toStatus", "VALIDATED")));
    }

    @Test
    void aCachedPeriodIsStillForbiddenWithoutAReaderRole() throws Exception {
        String route = stateDurationsOf(2075);
        read(route, "ADMIN");
        CacheStats before = cacheStats();

        for (String role : new String[] {"CITIZEN", "OPERATOR", "TECHNICIAN"}) {
            mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(get(route))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // Ni siquiera se llega a mirar la caché
        assertThat(cacheStats()).isEqualTo(before);
    }

    @Test
    void anAuditorGetsThePeriodKeptForAnAdminWithoutAnotherComputation() throws Exception {
        String route = stateDurationsOf(2076);
        reported(2076);
        String keptForTheAdmin = read(route, "ADMIN");
        reported(2076);
        CacheStats before = cacheStats();

        assertThat(read(route, "AUDITOR")).isEqualTo(keptForTheAdmin).contains("\"sampleSize\":1");

        CacheStats delta = cacheStats().minus(before);
        assertThat(delta.missCount()).isZero();
        assertThat(delta.hitCount()).isEqualTo(1);
    }
}
