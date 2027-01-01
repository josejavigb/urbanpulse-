package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.shared.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** El candidato está rechazado, obsoleto o ya unido con la otra superviviente (spec search/016, criterio 3). */
public class CandidateNotMergeableException extends DomainException {

    public CandidateNotMergeableException(UUID candidateId) {
        super(HttpStatus.CONFLICT, "DUPLICATE_CANDIDATE_NOT_MERGEABLE", "Candidate cannot be merged: " + candidateId);
    }
}
