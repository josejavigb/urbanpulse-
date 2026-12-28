package com.urbanpulse.audit.query;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.TestTokens;
import com.urbanpulse.audit.TestcontainersConfiguration;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
}
