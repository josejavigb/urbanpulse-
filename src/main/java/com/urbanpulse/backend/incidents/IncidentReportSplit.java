package com.urbanpulse.backend.incidents;

import java.time.Instant;
import java.util.UUID;

/**
 * Se publica en la transacción que separa un reporte a una incidencia nueva (spec incidents/018, ADR-0029). La nueva
 * no publica IncidentCreated. La entrega es al menos una vez.
 */
public record IncidentReportSplit(Long originId, UUID originUuid, Long newIncidentId, UUID newUuid, Long reportId,
                                  Long reporterId, Long actorId, Instant occurredAt) {
}
