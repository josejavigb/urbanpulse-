package com.urbanpulse.backend.incidents;

import java.util.UUID;

/** Resultado de separar un reporte (spec incidents/018): la incidencia de origen y la nueva. */
public record IncidentSplitResponse(Long originId, UUID originUuid, Long newIncidentId, UUID newUuid,
                                    int originReportCount) {
}
