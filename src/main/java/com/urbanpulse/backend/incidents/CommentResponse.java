package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Comentario de una incidencia que se devuelve al cliente (spec incidents/006). fromReporter distingue el de quien la
 * reportó del que escribe el personal, sin decir de qué reporte viene (spec frontend/023).
 */
public record CommentResponse(Long id, Long incidentId, Long authorId, String body, Instant createdAt,
                              boolean fromReporter) {
}
