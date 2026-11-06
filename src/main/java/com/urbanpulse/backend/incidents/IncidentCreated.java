package com.urbanpulse.backend.incidents;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): se ha registrado una incidencia. Se publica dentro de la
 * transaccion del alta; los consumidores escuchan tras el commit, sin bloquear el 201 (RF26).
 */
public record IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt) {
}
