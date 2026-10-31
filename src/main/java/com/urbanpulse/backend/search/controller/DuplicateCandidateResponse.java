package com.urbanpulse.backend.search.controller;

import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import java.time.Instant;
import java.util.UUID;

public record DuplicateCandidateResponse(
        UUID id,
        Long originalIncidentId,
        Long duplicateIncidentId,
        double similarityScore,
        CandidateStatus status,
        Instant createdAt,
        String decisionReason) {

    static DuplicateCandidateResponse from(DuplicateCandidate candidate) {
        return new DuplicateCandidateResponse(
                candidate.getId(),
                candidate.getOriginalIncidentId(),
                candidate.getDuplicateIncidentId(),
                candidate.getSimilarityScore(),
                candidate.getStatus(),
                candidate.getCreatedAt(),
                candidate.getDecisionReason());
    }
}
