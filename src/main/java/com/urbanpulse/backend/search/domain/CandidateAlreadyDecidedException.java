package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.shared.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class CandidateAlreadyDecidedException extends DomainException {

    public CandidateAlreadyDecidedException(UUID candidateId) {
        super(HttpStatus.CONFLICT, "DUPLICATE_CANDIDATE_ALREADY_DECIDED", "Candidate already decided: " + candidateId);
    }
}
