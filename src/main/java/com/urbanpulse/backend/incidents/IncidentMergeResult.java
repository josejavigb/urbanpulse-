package com.urbanpulse.backend.incidents;

import java.util.UUID;

/** Resultado de unir dos incidencias (spec incidents/018). reportCount son los reportes vigentes de la superviviente. */
public record IncidentMergeResult(Long survivorId, UUID survivorUuid, Long absorbedId, UUID absorbedUuid,
                                  int reportCount) {
}
