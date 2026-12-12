package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento de dominio (ADR-0004): se ha registrado una incidencia. Se publica dentro de la
 * transaccion del alta; los consumidores escuchan tras el commit, sin bloquear el 201 (RF26).
 * <p>
 * {@code incidentUuid} es el identificador estable de la incidencia (spec incidents/015). Una
 * publicacion guardada antes de ese cambio se deserializa con {@code incidentUuid} nulo.
 * {@code categoryId} puede ser nulo en altas sin categoría y publicaciones históricas.
 */
public record IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt,
                              UUID incidentUuid, Long categoryId) {
}
