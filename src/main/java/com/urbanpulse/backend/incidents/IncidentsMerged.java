package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.UUID;

/**
 * Se publica en la transacción que une dos incidencias (spec incidents/018, ADR-0029): la absorbida deja de estar
 * vigente y sus reportes pasan a la superviviente. La entrega es al menos una vez.
 */
public record IncidentsMerged(Long survivorId, UUID survivorUuid, Long absorbedId, UUID absorbedUuid, Long actorId,
                              Instant occurredAt) {
}
