package com.urbanpulse.backend.search.model;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.urbanpulse.backend.shared.DomainException;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class CandidateNotFoundException extends DomainException {

    public CandidateNotFoundException(UUID candidateId) {
        super("No existe el candidato " + candidateId);
    }
}
