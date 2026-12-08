package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * incident_status_changes_total en /actuator/prometheus del puerto de gestión (spec lifecycle/014, criterios 9 y 10;
 * ADR-0027). Con servidor real, como ManagementEndpointsIntegrationTest, porque lo que se prueba es en qué puerto
 * responde y qué sale en el texto de Prometheus.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class StatusChangeMetricsEndpointIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(316_000);
    private static final String SERIES = "incident_status_changes_total";
    private static final String REASON = "Motivo-de-prueba-de-la-metrica";
    private static final Pattern LINE = Pattern.compile("^" + SERIES + "\\{([^}]*)} (\\S+)$");
    private static final Pattern LABEL = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int apiPort;

    @LocalManagementPort
    private int managementPort;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void validate_thatCommits_raisesTheValidatedSeriesOnTheManagementPort() throws Exception {
        // given (criterio 9)
        long incidentId = reportedIncident();
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), Role.OPERATOR);
        double before = valuesByStatus(scrape()).get("VALIDATED");

        // when
        HttpResponse<String> response = validate(incidentId);

        // then
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(valuesByStatus(scrape()).get("VALIDATED")).isEqualTo(before + 1);
    }

    @Test
    void prometheus_onTheApiPort_stillReturns404() throws Exception {
        // when / then (criterio 9)
        assertThat(get(apiPort, "/actuator/prometheus").statusCode()).isEqualTo(404);
    }

    @Test
    void series_haveOnlyTheToStatusLabelWithTheEightStatusesAndNoPersonalData() throws Exception {
        // given (criterio 10): un cambio con id, correo y motivo reconocibles
        long incidentId = reportedIncident();
        long operator = NEXT_USER.incrementAndGet();
        LifecycleTestUsers.asUser(currentUserService, operator, Role.OPERATOR);
        assertThat(validate(incidentId).statusCode()).isEqualTo(200);

        // when
        List<String> lines = scrape().lines().filter(line -> line.startsWith(SERIES + "{")).toList();

        // then
        assertThat(lines).hasSize(IncidentStatus.values().length);
        assertThat(lines).allSatisfy(line -> {
            Map<String, String> labels = labelsOf(line);
            // Hoy no hay etiquetas comunes (shared/001): si se añaden, se admiten aquí además de to_status
            assertThat(labels).containsOnlyKeys("to_status");
            // Solo las etiquetas: el valor de la muestra (p. ej. "1.0") podría coincidir con un id pequeño
            assertThat(String.join(",", labels.values())).doesNotContain(String.valueOf(incidentId), String.valueOf(operator), REASON, "@",
                    "36.7196", "-4.4214");
        });
        assertThat(lines).extracting(line -> labelsOf(line).get("to_status"))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(IncidentStatus.values()).map(Enum::name).toList());
    }

    private long reportedIncident() {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private HttpResponse<String> validate(long incidentId) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + apiPort + "/api/v1/incidents/" + incidentId + ":validate"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"" + REASON + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String scrape() throws IOException, InterruptedException {
        HttpResponse<String> response = get(managementPort, "/actuator/prometheus");
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    private static Map<String, Double> valuesByStatus(String metrics) {
        Map<String, Double> values = new HashMap<>();
        metrics.lines().map(LINE::matcher).filter(Matcher::matches)
                .forEach(line -> values.put(labelsOf(line.group(0)).get("to_status"), Double.valueOf(line.group(2))));
        return values;
    }

    private static Map<String, String> labelsOf(String line) {
        Matcher series = LINE.matcher(line);
        assertThat(series.matches()).as(line).isTrue();
        Map<String, String> labels = new HashMap<>();
        Matcher label = LABEL.matcher(series.group(1));
        while (label.find()) {
            labels.put(label.group(1), label.group(2));
        }
        return labels;
    }

    private HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
