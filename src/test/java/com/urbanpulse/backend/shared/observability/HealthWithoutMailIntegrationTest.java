package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;

/**
 * Con el servidor de correo caído, la salud sigue en UP (spec shared/001; ADR-0013: el correo es un canal secundario y
 * el aviso en la aplicación es la garantía). Docker Compose usa /actuator/health para saber si el backend está listo:
 * un SMTP caído no puede marcarlo como caído. Lo encontró la prueba de humo, sin Mailpit arrancado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.mail.host=localhost", "spring.mail.port=1"})
@Import(TestcontainersConfiguration.class)
class HealthWithoutMailIntegrationTest {

    @LocalManagementPort
    private int managementPort;

    @Test
    @Tag("regression")
    void health_withTheMailServerDown_isUp() throws Exception {
        // when
        HttpResponse<String> health = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + managementPort + "/actuator/health")).build(),
                HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"");
    }
}
