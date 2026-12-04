package com.urbanpulse.backend.search.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface DuplicateCandidateRepository extends JpaRepository<DuplicateCandidate, UUID> {
    List<DuplicateCandidate> findByOriginalIncidentId(Long originalIncidentId);

    /** Incidencias que un operador confirmó como duplicado de otra; el mapa no las muestra (RF08). */
    @Query("""
            select distinct d.duplicateIncidentId from DuplicateCandidate d
            where d.status = com.urbanpulse.backend.search.domain.CandidateStatus.CONFIRMED""")
    List<Long> findConfirmedDuplicateIncidentIds();

    boolean existsByOriginalIncidentIdAndDuplicateIncidentId(
            Long originalIncidentId, Long duplicateIncidentId);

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