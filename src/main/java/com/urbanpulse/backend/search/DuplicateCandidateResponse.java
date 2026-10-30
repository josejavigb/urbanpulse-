package com.urbanpulse.backend.search;

import com.urbanpulse.backend.search.domain.CandidateStatus;

import java.time.Instant;

/**
 * Respuesta de un candidato a duplicado (spec search/005).
 */
public record DuplicateCandidateResponse(
        Long id,
        Long originalIncidentId,
        Long duplicateIncidentId,
        double score,
        CandidateStatus status,
        Instant createdAt,
        Instant reviewedAt,
        Long reviewedBy
) {}

