package com.urbanpulse.backend.search;

import com.urbanpulse.backend.search.domain.CandidateStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Respuesta de un candidato a duplicado (spec search/005).
 */
public record DuplicateCandidateResponse(
        UUID id,
        Long originalIncidentId,
        Long duplicateIncidentId,
        double similarityScore,
        CandidateStatus status,
        Instant createdAt,
        String decisionReason
) {}
