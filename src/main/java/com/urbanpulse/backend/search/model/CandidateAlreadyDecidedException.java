package com.urbanpulse.backend.search.model;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.urbanpulse.backend.shared.DomainException;

@ResponseStatus(HttpStatus.CONFLICT)
public class CandidateAlreadyDecidedException extends DomainException {

    public CandidateAlreadyDecidedException(UUID candidateId) {
        super("El candidato " + candidateId + " ya ha sido decidido");
    }
}
