package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/**
 * Actuator en el puerto de gestión (spec shared/001, criterios 1 a 4; ADR-0027). Con servidor real, porque lo que se
 * prueba es en qué puerto responde cada cosa. Los dos puertos son aleatorios en los tests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ManagementEndpointsIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int apiPort;

    @LocalManagementPort
    private int managementPort;

    @Test
    void healthAndPrometheus_answerOnTheManagementPortOnly() throws Exception {
        // when / then: criterio 1 (RQ-05)
        assertThat(get(managementPort, "/actuator/prometheus").statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        assertThat(get(apiPort, "/actuator/prometheus").statusCode()).isEqualTo(404);
        assertThat(get(apiPort, "/actuator/health").statusCode()).isEqualTo(404);
    }

    @Test
    void otherEndpoints_areNotExposed() throws Exception {
        // when / then: criterio 2
        for (String endpoint : new String[] {"env", "heapdump", "loggers", "beans"}) {
            assertThat(get(managementPort, "/actuator/" + endpoint).statusCode()).as(endpoint).isEqualTo(404);
        }
    }

    @Test
    void httpServerRequests_useTheRouteTemplateAndHaveBuckets() throws Exception {
        // given: criterio 3. Sin token da 401, pero el controlador ya ha resuelto la ruta
        get(apiPort, "/api/v1/incidents/987654");

        // when
        String metrics = get(managementPort, "/actuator/prometheus").body();

        // then: buckets con la plantilla, nunca con el id
        assertThat(metrics.lines()
                .filter(line -> line.startsWith("http_server_requests_seconds_bucket{"))
                .filter(line -> line.contains("uri=\"/api/v1/incidents/{id}\"")))
                .isNotEmpty();
        assertThat(metrics).doesNotContain("987654");
    }

    @Test
    void poolJvmAndTomcatMetrics_arePublished() throws Exception {
        // when
        String metrics = get(managementPort, "/actuator/prometheus").body();

        // then: criterio 4
        assertThat(metrics).contains("hikaricp_connections_acquire_seconds_bucket{")
                .contains("jvm_memory_used_bytes{")
                // jvm_gc_pause_seconds solo aparece tras la primera pausa del GC: esta existe siempre
                .contains("jvm_gc_memory_allocated_bytes_total")
                .contains("tomcat_threads_busy_threads");
    }

    private HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
