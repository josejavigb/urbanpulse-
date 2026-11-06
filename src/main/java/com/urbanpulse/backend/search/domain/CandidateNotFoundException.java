package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.shared.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class CandidateNotFoundException extends DomainException {

    public CandidateNotFoundException(UUID candidateId) {
        super(HttpStatus.NOT_FOUND, "DUPLICATE_CANDIDATE_NOT_FOUND", "Candidate not found: " + candidateId);
    }
}
