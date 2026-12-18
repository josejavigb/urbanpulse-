package com.urbanpulse.backend.shared.observability;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Métricas del registro de eventos (ADR-0004), por destino: cuántas publicaciones están sin completar y cuánto lleva
 * esperando la más antigua (spec shared/001, criterio 5; DD-007, 7.2). Son las señales de que un listener no da
 * abasto o de que su destino está caído.
 *
 * <ul>
 *   <li>Cada 15 s, con su propio planificador, una consulta lee solo las publicaciones sin completar, que usan el índice
 *   de {@code completion_date}. Desde la spec shared/004 las completadas se borran (ADR-0023), así que la tabla
 *   solo guarda las pendientes y las que se están entregando.</li>
 *   <li>Cada destino tiene sus dos gauges fijos, registrados una sola vez: una lectura de Prometheus nunca encuentra
 *   la serie a medio registrar. La antigüedad se calcula al leerla, desde la publicación más antigua: si un refresco se
 *   retrasa o falla, sigue creciendo y las alertas saltan igual.</li>
 *   <li>La etiqueta {@code listener} es la clase, el método y el tipo de evento, sin paquetes ni datos del evento. Si
 *   dos {@code listener_id} dieran la misma, se suman los pendientes y cuenta la publicación más antigua.</li>
 *   <li>Un destino conocido (con publicaciones al arrancar o con pendientes después) vale 0 cuando no le quedan
 *   pendientes, aunque sus publicaciones ya se hayan borrado.</li>
 * </ul>
 */
@Component
@EnableScheduling
class OutboxMetrics {

    private static final String PENDING = """
            select listener_id, count(*) as pending, min(publication_date) as oldest
            from event_publication
            where completion_date is null
            group by listener_id""";

    /** Solo en el primer refresco: los destinos que ya tienen publicaciones empiezan en 0, no sin serie. */
    private static final String ALL_LISTENERS = "select distinct listener_id from event_publication";

    private final JdbcTemplate jdbc;
    private final MeterRegistry registry;
    private final Clock clock;
    private final Map<String, Destination> destinations = new ConcurrentHashMap<>();
    private boolean seeded;

    OutboxMetrics(JdbcTemplate jdbc, MeterRegistry registry) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.clock = Clock.systemUTC();
    }

    /**
     * Vuelve a leer el registro de eventos. Lo llama el planificador; los tests, directamente. Es {@code synchronized}
     * para que dos refrescos no mezclen sus lecturas.
     */
    @Scheduled(fixedDelayString = "${urbanpulse.observability.outbox-refresh:15s}")
    synchronized void refresh() {
        if (!seeded) {
            jdbc.query(ALL_LISTENERS, row -> {
                destination(shortName(row.getString("listener_id")));
            });
            seeded = true;
        }
        Map<String, Destination.Snapshot> pending = new HashMap<>();
        jdbc.query(PENDING, row -> {
            Destination.Snapshot snapshot = new Destination.Snapshot(row.getLong("pending"),
                    row.getTimestamp("oldest").toInstant());
            pending.merge(shortName(row.getString("listener_id")), snapshot, Destination.Snapshot::plus);
        });
        pending.keySet().forEach(this::destination);
        destinations.forEach((name, destination) -> destination.update(pending.get(name)));
    }

    private Destination destination(String name) {
        return destinations.computeIfAbsent(name, key -> {
            Destination destination = new Destination(clock);
            Gauge.builder("sli_outbox_pending", destination, Destination::pending)
                    .description("Publicaciones del registro de eventos sin completar, por listener")
                    .tag("listener", key)
                    .strongReference(true)
                    .register(registry);
            Gauge.builder("sli_outbox_oldest_age", destination, Destination::oldestAgeSeconds)
                    .baseUnit("seconds")
                    .description("Segundos que lleva sin completar la publicación más antigua, por listener")
                    .tag("listener", key)
                    .strongReference(true)
                    .register(registry);
            return destination;
        });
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
        int end = listenerId.lastIndexOf(')');
        if (arguments < 0 || end < arguments) {
            return name;
        }
        StringBuilder simple = new StringBuilder();
        for (String type : listenerId.substring(arguments + 1, end).split(",")) {
            if (!type.isBlank()) {
                simple.append(simple.isEmpty() ? "" : ",").append(type.substring(type.lastIndexOf('.') + 1).strip());
            }
        }
        return name + "(" + simple + ")";
    }

    /** Lo último que se leyó de un destino; los gauges lo consultan en cada lectura de Prometheus. */
    private static final class Destination {

        private final Clock clock;
        private volatile Snapshot snapshot = Snapshot.NONE;

        Destination(Clock clock) {
            this.clock = clock;
        }

        void update(Snapshot latest) {
            snapshot = latest == null ? Snapshot.NONE : latest;
        }

        double pending() {
            return snapshot.pending();
        }

        double oldestAgeSeconds() {
            Instant oldest = snapshot.oldest();
            return oldest == null ? 0 : Math.max(0, Duration.between(oldest, clock.instant()).toMillis() / 1000.0);
        }

        record Snapshot(long pending, Instant oldest) {

            static final Snapshot NONE = new Snapshot(0, null);

            Snapshot plus(Snapshot other) {
                return new Snapshot(pending + other.pending, oldest.isBefore(other.oldest) ? oldest : other.oldest);
            }
        }
    }
}
