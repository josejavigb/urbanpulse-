package com.urbanpulse.externaldata.resolution;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Espejo JSON del sobre ADR-0023, sin dependencia binaria del monolito. */
public record ContextResolutionEnvelope(UUID eventId, String type, Integer version, Instant occurredAt,
        UUID incidentUuid, Object actor, Map<String,Object> data) { }
