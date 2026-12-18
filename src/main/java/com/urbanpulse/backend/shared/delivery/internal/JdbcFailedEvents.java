package com.urbanpulse.backend.shared.delivery.internal;

import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * La tabla failed_events (spec shared/004, criterios 12, 13 y 17). Guardar es idempotente por evento y destino y va en
 * su propia transacción, para que el listener solo complete la publicación cuando el evento ya está a salvo. La lista
 * va por cursor sobre (failed_at, event_id, destination). Una tarea diaria borra los de más de 30 días.
 */
@Component
@EnableScheduling
class JdbcFailedEvents implements FailedEvents {

    private static final Logger log = LoggerFactory.getLogger(JdbcFailedEvents.class);
    private static final Duration RETENTION = Duration.ofDays(30);
    private static final char SEPARATOR = '|';

    private static final RowMapper<FailedEvent> ROW = (row, i) -> new FailedEvent(
            row.getObject("event_id", UUID.class), row.getString("destination"), row.getString("type"),
            row.getInt("version"), row.getInt("status_code"), row.getTimestamp("failed_at").toInstant());

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    JdbcFailedEvents(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = Clock.systemUTC();
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String destination, EventEnvelope envelope, int statusCode) {
        jdbc.update("""
                insert into failed_events (event_id, destination, type, version, status_code, envelope, failed_at)
                values (?, ?, ?, ?, ?, cast(? as jsonb), ?)
                on conflict (event_id, destination) do update
                set status_code = excluded.status_code, failed_at = excluded.failed_at,
                    envelope = excluded.envelope, type = excluded.type, version = excluded.version
                """, envelope.eventId(), destination, envelope.type(), envelope.version(), statusCode,
                json.writeValueAsString(envelope), Timestamp.from(clock.instant()));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<FailedEvent> page(String pageToken, int pageSize) {
        List<FailedEvent> rows;
        if (pageToken == null) {
            rows = jdbc.query("""
                    select event_id, destination, type, version, status_code, failed_at from failed_events
                    order by failed_at desc, event_id desc, destination desc limit ?
                    """, ROW, pageSize + 1);
        } else {
            Cursor cursor = Cursor.decode(pageToken);
            rows = jdbc.query("""
                    select event_id, destination, type, version, status_code, failed_at from failed_events
                    where (failed_at, event_id, destination) < (?, ?, ?)
                    order by failed_at desc, event_id desc, destination desc limit ?
                    """, ROW, Timestamp.from(cursor.failedAt()), cursor.eventId(), cursor.destination(), pageSize + 1);
        }
        boolean hasNext = rows.size() > pageSize;
        List<FailedEvent> items = hasNext ? rows.subList(0, pageSize) : rows;
        String next = hasNext ? Cursor.of(items.get(pageSize - 1)).encode() : null;
        return new CursorPage<>(List.copyOf(items), next);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EventEnvelope> envelopeOf(String destination, UUID eventId) {
        return jdbc.query("select envelope from failed_events where destination = ? and event_id = ?",
                        (row, i) -> json.readValue(row.getString("envelope"), EventEnvelope.class), destination, eventId)
                .stream().findFirst();
    }

    @Override
    @Transactional
    public boolean delete(String destination, UUID eventId) {
        return jdbc.update("delete from failed_events where destination = ? and event_id = ?", destination,
                eventId) > 0;
    }

    /** Borra los eventos fallidos de más de 30 días (criterio 17). Lo llama el planificador; los tests, directamente. */
    @Scheduled(cron = "${urbanpulse.delivery.failed-events-cleanup-cron:0 40 3 * * *}")
    int deleteExpired() {
        int deleted = jdbc.update("delete from failed_events where failed_at < ?",
                Timestamp.from(clock.instant().minus(RETENTION)));
        if (deleted > 0) {
            log.info("Borrados {} eventos fallidos de más de {} días", deleted, RETENTION.toDays());
        }
        return deleted;
    }

    /** Posición de una página: la fecha, el evento y el destino de la última fila. */
    record Cursor(Instant failedAt, UUID eventId, String destination) {

        static Cursor of(FailedEvent event) {
            return new Cursor(event.failedAt(), event.eventId(), event.destination());
        }

        String encode() {
            String payload = failedAt + "" + SEPARATOR + eventId + SEPARATOR + destination;
            return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String token) {
            try {
                String[] parts = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8)
                        .split("\\|", 3);
                if (parts.length != 3 || parts[2].isBlank()) {
                    throw new PageCursor.InvalidPageTokenException(token);
                }
                return new Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]), parts[2]);
            } catch (IllegalArgumentException | DateTimeParseException e) {
                throw new PageCursor.InvalidPageTokenException(token);
            }
        }
    }
}
