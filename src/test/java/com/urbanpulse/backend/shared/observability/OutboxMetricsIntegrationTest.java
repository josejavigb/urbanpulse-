package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Métricas del registro de eventos contra PostgreSQL real (spec shared/001, criterio 5). Cada test usa una clase de
 * listener propia, así que no le afectan las publicaciones que dejen otros tests en la misma base de datos. El
 * refresco se llama directamente, sin esperar al planificador.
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

    private final String type = "Listener" + UUID.randomUUID().toString().replace("-", "");
    private final String listener = type + ".on(Evento)";
    private final String listenerId = "com.urbanpulse.backend.prueba." + type + ".on(com.urbanpulse.backend.Evento)";

    @AfterEach
    void removePublications() {
        jdbc.update("delete from event_publication where listener_id like ?", "%." + type + ".%");
    }

    @Test
    void refresh_withAnOldIncompletePublication_countsItAndItsAge() throws InterruptedException {
        // given: una publicación sin completar de hace 2 minutos
        UUID id = publication(listenerId, "now() - interval '2 minutes'");

        // when
        metrics.refresh();

        // then
        assertThat(gauge("sli_outbox_pending")).isEqualTo(1.0);
        double age = gauge("sli_outbox_oldest_age");
        assertThat(age).isGreaterThanOrEqualTo(60.0);

        // and: la antigüedad sigue creciendo sin otro refresco (si el planificador se retrasa, las alertas saltan igual)
        Thread.sleep(1_100);
        assertThat(gauge("sli_outbox_oldest_age")).isGreaterThan(age);

        // and: al completarla se borra (spec shared/004, criterio 4) y los dos vuelven a 0 para ese destino, sin
        // desaparecer
        jdbc.update("delete from event_publication where id = ?", id);
        metrics.refresh();
        assertThat(gauge("sli_outbox_pending")).isZero();
        assertThat(gauge("sli_outbox_oldest_age")).isZero();
    }

    @Test
    @Tag("regression")
    void refresh_withTwoMethodsOfTheSameListener_keepsOneValuePerMethod() {
        // given: como NotificationListener, la misma clase y el mismo método para dos tipos de evento
        publication(listenerId, "now() - interval '5 minutes'");
        publication(listenerId, "now() - interval '5 minutes'");
        publication("com.urbanpulse.backend.prueba." + type + ".on(com.urbanpulse.backend.OtroEvento)", "now()");

        // when
        metrics.refresh();

        // then
        assertThat(gauge("sli_outbox_pending")).isEqualTo(2.0);
        assertThat(gauge("sli_outbox_oldest_age")).isGreaterThanOrEqualTo(240.0);
        assertThat(gauge("sli_outbox_pending", type + ".on(OtroEvento)")).isEqualTo(1.0);
        assertThat(gauge("sli_outbox_oldest_age", type + ".on(OtroEvento)")).isLessThan(60.0);
    }

    @Test
    void refresh_withTwoListenerIdsWithTheSameShortName_addsThemUp() {
        // given: el mismo nombre corto en dos paquetes
        publication(listenerId, "now() - interval '5 minutes'");
        publication("com.urbanpulse.backend.otro." + type + ".on(com.urbanpulse.backend.otro.Evento)", "now()");

        // when
        metrics.refresh();

        // then: una sola serie, con la suma de pendientes y la mayor antigüedad
        assertThat(gauge("sli_outbox_pending")).isEqualTo(2.0);
        assertThat(gauge("sli_outbox_oldest_age")).isGreaterThanOrEqualTo(240.0);
    }

    @Test
    void shortName_keepsClassMethodAndEventTypeWithoutPackages() {
        assertThat(OutboxMetrics.shortName(
                "com.urbanpulse.backend.search.listener.IncidentCreatedDuplicateListener.on(com.urbanpulse.backend.incidents.IncidentCreated)"))
                .isEqualTo("IncidentCreatedDuplicateListener.on(IncidentCreated)");
        assertThat(OutboxMetrics.shortName("com.example.Listener.on(com.example.A, com.example.B)"))
                .isEqualTo("Listener.on(A,B)");
        assertThat(OutboxMetrics.shortName(listenerId)).isEqualTo(listener);
        assertThat(OutboxMetrics.shortName("com.example.Listener.on(com.example.A")).isEqualTo("Listener.on");
    }

    private UUID publication(String listenerId, String publicationDate) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into event_publication (id, listener_id, event_type, serialized_event, publication_date)
                values (?, ?, 'com.urbanpulse.backend.Evento', '{}', %s)""".formatted(publicationDate), id, listenerId);
        return id;
    }

    private double gauge(String name) {
        return gauge(name, listener);
    }

    private double gauge(String name, String listenerTag) {
        return registry.get(name).tag("listener", listenerTag).gauge().value();
    }
}
