package com.urbanpulse.backend.incidents;

import java.time.Instant;

/** Comentario de una incidencia que se devuelve al cliente (spec incidents/006). */
public record CommentResponse(Long id, Long incidentId, Long authorId, String body, Instant createdAt) {
}
