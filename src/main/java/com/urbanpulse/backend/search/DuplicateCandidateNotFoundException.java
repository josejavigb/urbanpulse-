package com.urbanpulse.backend.search;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/**
 * El candidato a duplicado con el id dado no existe (spec search/005).
 */
public class DuplicateCandidateNotFoundException extends DomainException {

    public DuplicateCandidateNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "DUPLICATE_CANDIDATE_NOT_FOUND",
                "No existe el candidato a duplicado con id " + id);
    }
}

