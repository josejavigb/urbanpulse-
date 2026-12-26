package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.BackendApplication;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Cierra el contexto que falló y arranca uno nuevo contra el mismo PostgreSQL. */
@Tag("regression")
class UrbanContextRestartIntegrationTest {
    @Test
    void restart_pendingPublication_recoversWithoutDuplicatingContext() {
        try (var postgres = new PostgreSQLContainer("postgres:16")) {
            postgres.start();
            Long incidentId;
            IncidentCreated event;
            try (var first = start(postgres, true)) {
                var incident = first.getBean(IncidentService.class).create(new ReportIncidentCommand(
                        "Reinicio P5", null, null, 36.72, -4.42, LocationSource.MANUAL, null));
                incidentId = incident.id();
                event = new IncidentCreated(incidentId, incident.latitude(), incident.longitude(), incident.createdAt(), UUID.randomUUID(), null);
                var jdbc = first.getBean(JdbcTemplate.class);
                await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                        assertThat(status(jdbc, incidentId)).isEqualTo("FAILED"));
                assertThat(first.getBean(UrbanContextRepository.class).existsById(incidentId)).isFalse();
            }
            // Ningún bean ni estado en memoria de la primera aplicación se reutiliza.
            try (var restarted = start(postgres, false)) {
                var jdbc = restarted.getBean(JdbcTemplate.class);
                var service = restarted.getBean(UrbanContextService.class);
                // Se completa y, desde la spec shared/004, se borra: sin fila y con el contexto ya guardado
                await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                    assertThat(restarted.getBean(UrbanContextRepository.class).existsById(incidentId)).isTrue();
                    assertThat(status(jdbc, incidentId)).isNull();
                });
                var recovered = service.findByIncidentId(incidentId);
                assertThat(recovered.incidentId()).isEqualTo(incidentId);
                assertThat(recovered.sources()).hasSize(3);
                assertThat(recovered.quality()).isEqualTo(ContextQuality.UNAVAILABLE);
                service.enrich(event);
                assertThat(service.findByIncidentId(incidentId)).isEqualTo(recovered);
                assertThat(restarted.getBean(ExternalObservationRepository.class).findByIncidentId(incidentId)).hasSize(3);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM event_publication
                        WHERE lower(listener_id) LIKE '%urbancontextlistener%'
                        """, Long.class))
                        .isZero();
            }
        }
    }

    private static ConfigurableApplicationContext start(PostgreSQLContainer postgres, boolean failConsumer) {
        var builder = new SpringApplicationBuilder(BackendApplication.class)
                .web(WebApplicationType.NONE)
                .sources(TestIdentity.class)
                .initializers(context -> context.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                        "restart-test", Map.of("spring.datasource.url", postgres.getJdbcUrl(),
                        "spring.datasource.username", postgres.getUsername(),
                        "spring.datasource.password", postgres.getPassword(),
                        "urbanpulse.context.import-enabled", "false"))));
        if (failConsumer) { builder.sources(FailedConsumer.class); }
        return builder.run();
    }

    private static String status(JdbcTemplate jdbc, Long incidentId) {
        var statuses = jdbc.queryForList("""
                SELECT status FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?
                  AND lower(listener_id) LIKE '%urbancontextlistener%'
                """, String.class, IncidentCreated.class.getName(), incidentId.toString());
        return statuses.isEmpty() ? null : statuses.get(0);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestIdentity {
        @Bean @Primary
        com.urbanpulse.backend.identity.CurrentUserService testIdentity() {
            var users = mock(com.urbanpulse.backend.identity.CurrentUserService.class);
            when(users.currentUserId()).thenReturn(1L);
            return users;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FailedConsumer {
        @Bean @Primary
        UrbanContextService failedUrbanContextService() {
            var service = mock(UrbanContextService.class);
            doThrow(new IllegalStateException("Fallo simulado antes del reinicio"))
                    .when(service).enrich(any(IncidentCreated.class));
            return service;
        }
    }
}
