package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Métricas del registro de eventos contra PostgreSQL real (spec shared/001, criterio 5). Cada test usa un listener
 * propio, así que no le afectan las publicaciones que dejen otros tests en la misma base de datos. El refresco se
 * llama directamente, sin esperar al planificador.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OutboxMetricsIntegrationTest {

    @Autowired
    private OutboxMetrics metrics;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private JdbcTemplate jdbc;

    private final String listener = "Listener" + UUID.randomUUID().toString().replace("-", "") + ".on";
    private final String listenerId = "com.urbanpulse.backend.prueba." + listener + "(com.urbanpulse.backend.Evento)";

    @AfterEach
    void removePublications() {
        jdbc.update("delete from event_publication where listener_id = ?", listenerId);
    }

    @Test
    void refresh_withAnOldIncompletePublication_countsItAndItsAge() {
        // given: una publicación sin completar de hace 2 minutos
        UUID id = publication("now() - interval '2 minutes'");

        // when
        metrics.refresh();

        // then
        assertThat(gauge("sli_outbox_pending")).isEqualTo(1.0);
        assertThat(gauge("sli_outbox_oldest_age")).isGreaterThanOrEqualTo(60.0);

        // and: al completarla, los dos vuelven a 0 para ese destino
        jdbc.update("update event_publication set completion_date = now() where id = ?", id);
        metrics.refresh();
        assertThat(gauge("sli_outbox_pending")).isZero();
        assertThat(gauge("sli_outbox_oldest_age")).isZero();
    }

    @Test
    void shortName_keepsClassAndMethodWithoutPackageOrArguments() {
        assertThat(OutboxMetrics.shortName(
                "com.urbanpulse.backend.search.listener.IncidentCreatedDuplicateListener.on(com.urbanpulse.backend.incidents.IncidentCreated)"))
                .isEqualTo("IncidentCreatedDuplicateListener.on");
        assertThat(OutboxMetrics.shortName(listenerId)).isEqualTo(listener);
    }

    private UUID publication(String publicationDate) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into event_publication (id, listener_id, event_type, serialized_event, publication_date)
                values (?, ?, 'com.urbanpulse.backend.Evento', '{}', %s)""".formatted(publicationDate), id, listenerId);
        return id;
    }

    private double gauge(String name) {
        return registry.get(name).tag("listener", listener).gauge().value();
    }
}
