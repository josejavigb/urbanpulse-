package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El candidato a duplicado ya tiene una decisión y no puede revisarse de nuevo (spec search/005).
 */
public class CandidateAlreadyReviewedException extends DomainException {

    public CandidateAlreadyReviewedException(Long id) {
        super(HttpStatus.CONFLICT, "CANDIDATE_ALREADY_REVIEWED",
                "El candidato a duplicado " + id + " ya ha sido revisado");
    }
}

