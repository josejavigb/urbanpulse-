package com.urbanpulse.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** Sin conexiones libres, el fallo se conoce antes de que la aplicación se canse de esperar. */
@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=2")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConnectionTimeoutIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private DataSource dataSource;

    @Test
    void withoutFreeConnectionsAnEventGets500BeforeTheFiveSecondsTheApplicationWaits() throws Exception {
        String event = """
                {"eventId":"%s","type":"INCIDENT_CREATED","version":1,"occurredAt":"2026-12-01T10:00:00Z"}"""
                .formatted(UUID.randomUUID());
        List<Connection> busy = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                busy.add(dataSource.getConnection());
            }
            long start = System.nanoTime();
            MockHttpServletResponse response = mvc.perform(post("/internal/v1/audit-events")
                            .header("X-Service-Key", "test-service-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(event))
                    .andReturn().getResponse();
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(response.getStatus()).isEqualTo(500);
            assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("\"code\":\"INTERNAL_ERROR\"");
            assertThat(elapsed).isLessThan(Duration.ofSeconds(5));
        } finally {
            for (Connection connection : busy) {
                connection.close();
            }
        }
    }
}
