package com.urbanpulse.externaldata;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** La pérdida de SU base impide atender, pero no provoca un bucle de reinicios de liveness. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0", "spring.datasource.hikari.connection-timeout=500",
        "spring.datasource.hikari.validation-timeout=250"})
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class ExternalDataHealthIntegrationTest {

    @LocalManagementPort int port;
    @Autowired PostgreSQLContainer postgres;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void healthAndReadiness_followTheDatabase_whileLivenessStaysUp() throws Exception {
        assertStatus("/actuator/health", 200, "UP");
        assertStatus("/actuator/health/readiness", 200, "UP");
        assertStatus("/actuator/health/liveness", 200, "UP");
        postgres.stop();
        assertStatus("/actuator/health", 503, "DOWN");
        assertStatus("/actuator/health/readiness", 503, "DOWN");
        assertStatus("/actuator/health/liveness", 200, "UP");
    }

    private void assertStatus(String path, int status, String health) throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.body()).contains("\"status\":\"" + health + "\"");
    }
}
