package com.urbanpulse.backend;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Apoyo para los tests de publicaciones antiguas del registro de eventos. Desde la spec shared/004 cada publicación se
 * borra al completarse (ADR-0023), así que ya no se puede esperar a que termine y reescribirla. En su lugar:
 * <ol>
 *   <li>{@link #capture} lee las publicaciones de un evento <b>dentro de la transacción que lo publica</b>, antes del
 *   commit, cuando ya están en la tabla y ningún listener las ha completado;</li>
 *   <li>después de que los listeners las procesen y se borren, {@link #insertPending} vuelve a meter una copia sin
 *   completar, con el JSON que quiera el test (por ejemplo, el formato de antes de añadir un campo), lista para
 *   reenviarse.</li>
 * </ol>
 */
public final class EventPublicationTestSupport {

    /** Una publicación tal como está en event_publication: un listener, el tipo y el evento en JSON. */
    public record Publication(String listenerId, String eventType, String serializedEvent) {
    }

    private EventPublicationTestSupport() {
    }

    /**
     * Las publicaciones del tipo de evento cuyo JSON tiene {@code jsonKey} igual a {@code value}. Se llama dentro de la
     * transacción que publica el evento.
     */
    public static List<Publication> capture(JdbcTemplate jdbc, Class<?> eventType, String jsonKey, String value) {
        return jdbc.query("""
                SELECT listener_id, event_type, serialized_event FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> ? = ?
                """, (row, i) -> new Publication(row.getString("listener_id"), row.getString("event_type"),
                row.getString("serialized_event")), eventType.getName(), jsonKey, value);
    }

    /**
     * Mete una copia sin completar de la publicación, con otro id y el JSON indicado, publicada hace un minuto. Se
     * vuelve a entregar con IncompleteEventPublications.
     */
    public static void insertPending(JdbcTemplate jdbc, Publication publication, String serializedEvent) {
        jdbc.update("""
                INSERT INTO event_publication (id, listener_id, event_type, serialized_event, publication_date)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), publication.listenerId(), publication.eventType(), serializedEvent,
                Timestamp.from(Instant.now().minusSeconds(60)));
    }

    /** Cuántas publicaciones del tipo con ese valor en el JSON siguen sin completar. */
    public static int pending(JdbcTemplate jdbc, Class<?> eventType, String jsonKey, String value) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> ? = ? AND completion_date IS NULL
                """, Integer.class, eventType.getName(), jsonKey, value);
    }
}
