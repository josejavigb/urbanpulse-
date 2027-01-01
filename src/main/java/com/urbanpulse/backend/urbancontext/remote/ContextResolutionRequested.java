package com.urbanpulse.backend.urbancontext.remote;

import java.time.Instant;
import java.util.UUID;

/** Identidad creada una vez en la transacción original; el registro JDBC conserva todos los reintentos. */
public record ContextResolutionRequested(UUID eventId, Long incidentId, UUID incidentUuid,
        double latitude, double longitude, Instant reportedAt) { }
