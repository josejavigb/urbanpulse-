package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;

/** Usa los dos puertos reales, no un MockMvc que pudiera ocultar una exposición accidental. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
@Import(TestcontainersConfiguration.class)
class ManagementEndpointTest {

    @LocalServerPort int applicationPort;
    @LocalManagementPort int managementPort;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void management_isOnItsOwnPort_andOnlyExposesHealthAndMetrics() throws Exception {
        assertThat(managementPort).isNotEqualTo(applicationPort);
        assertThat(get(applicationPort, "/actuator/health").statusCode()).isEqualTo(404);
        assertThat(get(applicationPort, "/actuator/prometheus").statusCode()).isEqualTo(404);
        assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        assertThat(get(managementPort, "/actuator/env").statusCode()).isEqualTo(404);
        assertThat(get(managementPort, "/actuator/configprops").statusCode()).isEqualTo(404);
    }

    @Test
    void prometheus_exposesJvmHttpAndPool_withoutBusinessLabels() throws Exception {
        get(applicationPort, "/missing/123");
        get(applicationPort, "/missing/456");
        get(managementPort, "/actuator/health");
        var response = get(managementPort, "/actuator/prometheus");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("jvm_memory_used_bytes", "hikaricp_connections_max",
                "http_server_requests_seconds_count");
        assertThat(response.body()).doesNotContain("incident_id=", "user_id=", "latitude=", "longitude=", "api_key=",
                "uri=\"/missing/123\"", "uri=\"/missing/456\"");
    }

    @Test
    void requestId_isReturnedOnTheApplicationPort() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + applicationPort + "/missing"))
                .header("X-Request-ID", "external-test.01").GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("X-Request-ID")).contains("external-test.01");
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
