package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): un operador ha pedido informacion sobre una incidencia (spec lifecycle/003). Se
 * publica dentro de la transaccion de "solicitar informacion", que no cambia el estado y por eso no publica
 * IncidentStatusChanged. occurredAt es el createdAt del StatusChange guardado.
 */
public record InformationRequested(Long incidentId, Long actorId, String reason, Instant occurredAt) {
}
