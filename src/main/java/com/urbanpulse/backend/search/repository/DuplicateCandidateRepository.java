package com.urbanpulse.backend.search.repository;

import com.urbanpulse.backend.search.model.DuplicateCandidate;
import com.urbanpulse.backend.search.model.CandidateStatus;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface DuplicateCandidateRepository extends JpaRepository<DuplicateCandidate, UUID> {
    List<DuplicateCandidate> findByOriginalIncidentId(Long originalIncidentId);

    boolean existsByOriginalIncidentIdAndDuplicateIncidentId(
            Long originalIncidentId, Long duplicateIncidentId);

    List<DuplicateCandidate> findByStatusOrderBySimilarityScoreDescIdDesc(
            CandidateStatus status, Limit limit);

    @Query("""
            select d from DuplicateCandidate d
            where d.status = :status
              and (d.similarityScore < :score
                   or (d.similarityScore = :score and d.id < :id))
            order by d.similarityScore desc, d.id desc""")
    List<DuplicateCandidate> findByStatusAfterCursor(
            @Param("status") CandidateStatus status,
            @Param("score") double score,
            @Param("id") UUID id,
            Limit limit);

    List<DuplicateCandidate> findByDuplicateIncidentIdAndStatusOrderBySimilarityScoreDescIdDesc(
            Long duplicateIncidentId, CandidateStatus status, Limit limit);

    @Query("""
            select d from DuplicateCandidate d
            where d.duplicateIncidentId = :duplicateIncidentId
              and d.status = :status
              and (d.similarityScore < :score
                   or (d.similarityScore = :score and d.id < :id))
            order by d.similarityScore desc, d.id desc""")
    List<DuplicateCandidate> findByDuplicateIncidentIdAndStatusAfterCursor(
            @Param("duplicateIncidentId") Long duplicateIncidentId,
            @Param("status") CandidateStatus status,
            @Param("score") double score,
            @Param("id") UUID id,
            Limit limit);
}