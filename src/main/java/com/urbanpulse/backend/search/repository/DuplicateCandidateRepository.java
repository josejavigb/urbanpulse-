package com.urbanpulse.backend.search.repository;

import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.model.CandidateStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface DuplicateCandidateRepository extends JpaRepository<DuplicateCandidate, UUID> {
    List<DuplicateCandidate> findByOriginalIncidentId(Long originalIncidentId);
    List<DuplicateCandidate> findByStatus(CandidateStatus status);
}