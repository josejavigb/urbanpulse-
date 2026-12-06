package com.urbanpulse.backend.shared.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Métricas del registro de eventos (ADR-0004), por destino: cuántas publicaciones están sin completar y cuánto lleva
 * esperando la más antigua (spec shared/001, criterio 5; DD-007, 7.2). Son las señales de que un listener no da
 * abasto o de que su destino está caído.
 *
 * <p>Se recalculan cada 15 s, al ritmo de la lectura de Prometheus, con su propio planificador. La consulta lee solo
 * las publicaciones sin completar, que usan el índice de {@code completion_date}: las completadas no se borran y
 * recorrerlas todas cada 15 s cargaría la base de datos que se está midiendo. La etiqueta {@code listener} es la clase,
 * el método y el tipo de evento del listener, sin paquete ni datos del evento. Un destino conocido (con publicaciones
 * al arrancar o con pendientes después) vale 0 cuando no le quedan pendientes.
 */
@Component
@EnableScheduling
class OutboxMetrics {

    private static final String PENDING = """
            select listener_id, count(*) as pending,
                   extract(epoch from now() - min(publication_date)) as oldest_age_seconds
            from event_publication
            where completion_date is null
            group by listener_id""";

    /** Solo en el primer refresco: los destinos que ya tienen publicaciones empiezan en 0, no sin serie. */
    private static final String ALL_LISTENERS = "select distinct listener_id from event_publication";

    private final JdbcTemplate jdbc;
    private final MultiGauge pending;
    private final MultiGauge oldestAge;
    private final Set<String> known = ConcurrentHashMap.newKeySet();
    private volatile boolean seeded;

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
        if (!seeded) {
            jdbc.query(ALL_LISTENERS, row -> {
                known.add(shortName(row.getString("listener_id")));
            });
            seeded = true;
        }
        // Una fila por etiqueta: si dos listener_id dieran el mismo nombre, se suman y se toma la mayor antigüedad
        Map<String, Listener> listeners = new TreeMap<>();
        known.forEach(name -> listeners.put(name, new Listener(0, 0)));
        jdbc.query(PENDING, row -> {
            String name = shortName(row.getString("listener_id"));
            known.add(name);
            listeners.merge(name, new Listener(row.getLong("pending"), row.getDouble("oldest_age_seconds")),
                    Listener::plus);
        });
        pending.register(listeners.entrySet().stream()
                .map(entry -> MultiGauge.Row.of(Tags.of("listener", entry.getKey()), entry.getValue().pending()))
                .toList(), true);
        oldestAge.register(listeners.entrySet().stream()
                .map(entry -> MultiGauge.Row.of(Tags.of("listener", entry.getKey()), entry.getValue().oldestAgeSeconds()))
                .toList(), true);
    }

    /**
     * De {@code com.urbanpulse.backend.lifecycle.notification.NotificationListener.on(com.urbanpulse.backend.lifecycle.CommentAdded)}
     * deja {@code NotificationListener.on(CommentAdded)}: corto para los paneles, sin datos del evento, y distinto para
     * cada método de un mismo listener.
     */
    static String shortName(String listenerId) {
        int arguments = listenerId.indexOf('(');
        String method = arguments >= 0 ? listenerId.substring(0, arguments) : listenerId;
        int methodStart = method.lastIndexOf('.');
        int typeStart = methodStart > 0 ? method.lastIndexOf('.', methodStart - 1) : -1;
        String name = method.substring(typeStart + 1);
        if (arguments < 0) {
            return name;
        }
        String types = listenerId.substring(arguments + 1, listenerId.lastIndexOf(')'));
        StringBuilder simple = new StringBuilder();
        for (String type : types.split(",")) {
            if (!type.isBlank()) {
                simple.append(simple.isEmpty() ? "" : ",").append(type.substring(type.lastIndexOf('.') + 1).strip());
            }
        }
        return name + "(" + simple + ")";
    }

    private record Listener(long pending, double oldestAgeSeconds) {

        Listener plus(Listener other) {
            return new Listener(pending + other.pending, Math.max(oldestAgeSeconds, other.oldestAgeSeconds));
        }
    }
}
