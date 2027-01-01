package com.urbanpulse.backend.urbancontext;

import java.time.Instant;
import java.util.Set;

/** Conjunto completo, vacío=sin distrito. Consumidores conservan solo la proyección más reciente. */
public record IncidentDistrictsChanged(Long incidentId,Set<String> districtIds,Instant occurredAt) {
    public IncidentDistrictsChanged { districtIds=Set.copyOf(districtIds); }
}
