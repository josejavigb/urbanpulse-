package com.urbanpulse.backend.search.service;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.search.model.CandidateNotFoundException;
import com.urbanpulse.backend.search.model.CandidateStatus;
import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.repository.DuplicateCandidateRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DuplicateSearchService {

    private final DuplicateCandidateRepository repository;
    private final CurrentUserService currentUserService;

    public DuplicateSearchService(
            DuplicateCandidateRepository repository, CurrentUserService currentUserService) {
        this.repository = repository;
        this.currentUserService = currentUserService;
    }

    @Transactional(readOnly = true)
    public List<DuplicateCandidate> getCandidatesForIncident(Long incidentId) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        return repository.findByOriginalIncidentId(incidentId);
    }

    @Transactional
    public DuplicateCandidate confirm(UUID candidateId, String reason) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        return decide(candidateId, CandidateStatus.CONFIRMED, reason);
    }

    @Transactional
    public DuplicateCandidate reject(UUID candidateId, String reason) {
        currentUserService.requireAnyRole(Role.OPERATOR);
        return decide(candidateId, CandidateStatus.REJECTED, reason);
    }

    private DuplicateCandidate decide(UUID candidateId, CandidateStatus decision, String reason) {
        DuplicateCandidate candidate = repository.findById(candidateId)
                .orElseThrow(() -> new CandidateNotFoundException(candidateId));
        candidate.decide(decision, reason);
        return repository.save(candidate);
    }
}
