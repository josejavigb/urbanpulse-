package com.urbanpulse.backend.shared.delivery;

import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Los eventos que un receptor rechazó de forma definitiva (ADR-0023, spec shared/004). Uno por evento y destino.
 */
public interface FailedEvents {

    /**
     * Guarda el evento rechazado o, si ya estaba, actualiza su código y su fecha. Va en su propia transacción. Si no
     * puede, lanza: la publicación queda pendiente y nada se pierde.
     */
    void record(String destination, EventEnvelope envelope, int statusCode);

    /**
     * Los eventos fallidos, del más reciente al más antiguo, paginados por cursor. Sin el sobre, que puede llevar datos
     * personales.
     *
     * @throws com.urbanpulse.backend.shared.PageCursor.InvalidPageTokenException si el token no se puede leer
     */
    CursorPage<FailedEvent> page(String pageToken, int pageSize);

    /** El sobre guardado de un evento fallido, para reenviarlo. */
    Optional<EventEnvelope> envelopeOf(String destination, UUID eventId);

    /** Borra el evento fallido; false si no estaba. */
    boolean delete(String destination, UUID eventId);

    /**
     * Un evento fallido, sin su sobre.
     */
    record FailedEvent(UUID eventId, String destination, String type, int version, int statusCode, Instant failedAt) {
    }
}
