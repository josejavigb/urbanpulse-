package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): se ha anadido un comentario a una incidencia. Se publica dentro de la transaccion del
 * comentario; lo escucha lifecycle para avisar al operador que pidio informacion (spec lifecycle/003, deuda D-21).
 */
public record CommentAdded(Long incidentId, Long commentId, Long authorId, Instant createdAt) {
}
