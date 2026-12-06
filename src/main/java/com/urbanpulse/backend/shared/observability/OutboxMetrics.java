package com.urbanpulse.backend.shared.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Métricas del registro de eventos (ADR-0004), por destino: cuántas publicaciones están sin completar y cuánto lleva
 * esperando la más antigua (spec shared/001, criterio 5; DD-007, 7.2). Son las señales de que un listener no da
 * abasto o de que su destino está caído.
 *
 * <p>Se recalculan cada 15 s, al ritmo de la lectura de Prometheus, con una sola consulta agregada. La etiqueta
 * {@code listener} es la clase y el método del listener, sin paquete ni datos del evento. Un destino con publicaciones
 * registradas y ninguna pendiente vale 0; uno sin ninguna publicación no aparece.
 */
@Component
@EnableScheduling
class OutboxMetrics {

    private static final String QUERY = """
            select listener_id,
                   count(*) filter (where completion_date is null) as pending,
                   coalesce(extract(epoch from now() - min(publication_date) filter (where completion_date is null)), 0)
                       as oldest_age_seconds
            from event_publication
            group by listener_id""";

    private final JdbcTemplate jdbc;
    private final MultiGauge pending;
    private final MultiGauge oldestAge;

    OutboxMetrics(JdbcTemplate jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        this.pending = MultiGauge.builder("sli_outbox_pending")
                .description("Publicaciones del registro de eventos sin completar, por listener")
                .register(registry);
        this.oldestAge = MultiGauge.builder("sli_outbox_oldest_age")
                .baseUnit("seconds")
                .description("Segundos que lleva sin completar la publicación más antigua, por listener")
                .register(registry);
    }

    /** Vuelve a leer el registro de eventos. Lo llama el planificador; los tests, directamente. */
    @Scheduled(fixedDelayString = "${urbanpulse.observability.outbox-refresh:15s}")
    void refresh() {
        List<Listener> listeners = jdbc.query(QUERY, (row, n) -> new Listener(shortName(row.getString("listener_id")),
                row.getLong("pending"), row.getDouble("oldest_age_seconds")));
        pending.register(listeners.stream()
                .map(listener -> MultiGauge.Row.of(Tags.of("listener", listener.name()), listener.pending()))
                .toList(), true);
        oldestAge.register(listeners.stream()
                .map(listener -> MultiGauge.Row.of(Tags.of("listener", listener.name()), listener.oldestAgeSeconds()))
                .toList(), true);
    }

    /**
     * De {@code com.urbanpulse.backend.search.listener.IncidentCreatedDuplicateListener.on(…IncidentCreated)} deja
     * {@code IncidentCreatedDuplicateListener.on}: corto para los paneles y sin datos del evento.
     */
    static String shortName(String listenerId) {
        String withoutArguments = listenerId.contains("(") ? listenerId.substring(0, listenerId.indexOf('(')) : listenerId;
        int method = withoutArguments.lastIndexOf('.');
        int type = method > 0 ? withoutArguments.lastIndexOf('.', method - 1) : -1;
        return withoutArguments.substring(type + 1);
    }

    private record Listener(String name, long pending, double oldestAgeSeconds) {
    }
}
