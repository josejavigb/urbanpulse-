package com.urbanpulse.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** Lo que Prometheus lee del servicio, con servidor real porque importa en qué puerto responde cada cosa. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(TestcontainersConfiguration.class)
class MetricsIntegrationTest {

    private static final String RECEIVE = "/internal/v1/audit-events";
    private static final String READ = "/api/v1/audit-events";

    // Valores que no pueden aparecer por casualidad en la salida
    private static final String EVENT_ID = "cafecafe-cafe-cafe-cafe-cafecafecafe";
    private static final String INCIDENT = "deadbeef-dead-beef-dead-beefdeadbeef";
    private static final String ACTOR = "987654321";
    private static final String RESOURCE = "876543219";

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int apiPort;

    @LocalManagementPort
    private int managementPort;

    @Test
    void theReceiverCountsNewRepeatedAndRejectedEventsAndNoLabelCarriesIds() throws Exception {
        String event = """
                {"eventId":"%s","type":"INCIDENT_CREATED","version":1,"occurredAt":"2026-12-01T10:00:00Z",
                 "incidentUuid":"%s","actor":{"id":%s,"role":"OPERATOR"},"data":{"resourceId":%s}}"""
                .formatted(EVENT_ID, INCIDENT, ACTOR, RESOURCE);

        assertThat(receive(event)).isEqualTo(201);
        assertThat(receive(event)).isEqualTo(200);
        assertThat(receive("{\"eventId\":\"" + EVENT_ID + "\",\"version\":1}")).isEqualTo(422);
        assertThat(get(apiPort, READ + "?incidentUuid=" + INCIDENT + "&actorId=" + ACTOR,
                "Authorization", "Bearer " + TestTokens.token("AUDITOR")).statusCode()).isEqualTo(200);
        // Una ruta que no existe no puede acabar de etiqueta
        get(apiPort, "/api/v1/audit-events/" + RESOURCE);

        // La petición se anota justo después de responder
        String metrics = await().atMost(Duration.ofSeconds(5))
                .until(() -> get(managementPort, "/actuator/prometheus").body(),
                        body -> !requests(body, "count", READ, "status=\"200\"").isEmpty());

        for (String status : List.of("201", "200", "422")) {
            assertThat(requests(metrics, "count", RECEIVE, "status=\"" + status + "\""))
                    .as("status %s", status).singleElement().asString().endsWith(" 1");
        }
        assertThat(requests(metrics, "bucket", READ, "le=\"0.5\"")).isNotEmpty();
        assertThat(metrics).doesNotContain(EVENT_ID, INCIDENT, ACTOR, RESOURCE);
    }

    @Test
    void theCacheCountsHitsMissesAndEvictionsAndNoLabelCarriesTheDates() throws Exception {
        String route = "/api/v1/audit-stats/state-durations?from=2087-03-13&to=2087-04-17";
        String token = "Bearer " + TestTokens.token("AUDITOR");
        String before = get(managementPort, "/actuator/prometheus").body();

        assertThat(get(apiPort, route, "Authorization", token).statusCode()).isEqualTo(200);
        assertThat(get(apiPort, route, "Authorization", token).statusCode()).isEqualTo(200);

        String after = get(managementPort, "/actuator/prometheus").body();
        assertThat(cacheMetric(after, "cache_gets_total", "result=\"miss\"")
                - cacheMetric(before, "cache_gets_total", "result=\"miss\"")).isEqualTo(1);
        assertThat(cacheMetric(after, "cache_gets_total", "result=\"hit\"")
                - cacheMetric(before, "cache_gets_total", "result=\"hit\"")).isEqualTo(1);
        assertThat(cacheMetric(after, "cache_evictions_total", "")).isNotNegative();
        assertThat(cacheMetric(after, "cache_size", "")).isPositive();
        assertThat(after).doesNotContain("2087-03-13", "2087-04-17");
    }

    // La única serie de esa métrica en la caché de state-durations; falla si no existe
    private static double cacheMetric(String metrics, String name, String label) {
        List<String> lines = metrics.lines()
                .filter(line -> line.startsWith(name + "{"))
                .filter(line -> line.contains("cache=\"state-durations\"") && line.contains(label))
                .toList();
        assertThat(lines).as("%s %s", name, label).hasSize(1);
        return Double.parseDouble(lines.get(0).substring(lines.get(0).lastIndexOf(' ') + 1));
    }

    @Test
    void actuatorOnlyAnswersOnTheManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/prometheus").statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/env").statusCode()).isEqualTo(404);
        assertThat(get(apiPort, "/actuator/health").statusCode()).isEqualTo(404);
        assertThat(get(apiPort, "/actuator/prometheus").statusCode()).isEqualTo(404);
    }

    private static List<String> requests(String metrics, String suffix, String uri, String label) {
        return metrics.lines()
                .filter(line -> line.startsWith("http_server_requests_seconds_" + suffix + "{"))
                .filter(line -> line.contains("uri=\"" + uri + "\"") && line.contains(label))
                .toList();
    }

    private int receive(String body) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(apiPort, RECEIVE))
                .header("Content-Type", "application/json")
                .header("X-Service-Key", "test-service-key")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private HttpResponse<String> get(int port, String path, String... headers)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(uri(port, path)).GET();
        if (headers.length > 0) {
            request.headers(headers);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static URI uri(int port, String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
