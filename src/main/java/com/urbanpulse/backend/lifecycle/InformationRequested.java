package com.urbanpulse.backend.lifecycle;

import java.time.Instant;

/**
 * Evento de dominio (ADR-0004): un operador ha pedido información sobre una incidencia (spec lifecycle/003). Se
 * publica dentro de la transacción de "solicitar información", que no cambia el estado y por eso no publica
 * IncidentStatusChanged. occurredAt es el createdAt del StatusChange guardado.
 */
public record InformationRequested(Long incidentId, Long actorId, String reason, Instant occurredAt) {
}
