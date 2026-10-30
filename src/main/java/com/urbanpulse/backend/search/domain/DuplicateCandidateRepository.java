package com.urbanpulse.backend.search.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface DuplicateCandidateRepository extends JpaRepository<DuplicateCandidate, Long> {

    /**
     * Comprueba si ya existe el par (original, duplicado) para garantizar idempotencia (spec 006).
     */
    boolean existsByOriginalIncidentIdAndDuplicateIncidentId(
            Long originalIncidentId, Long duplicateIncidentId);

    List<DuplicateCandidate> findByDuplicateIncidentIdAndStatusOrderByScoreDescIdDesc(
            Long duplicateIncidentId, CandidateStatus status, Limit limit);

    @Query("""
            select d from DuplicateCandidate d
            where d.duplicateIncidentId = :duplicateIncidentId
              and d.status = :status
              and (d.score < :score or (d.score = :score and d.id < :id))
            order by d.score desc, d.id desc""")
    List<DuplicateCandidate> findByDuplicateIncidentIdAndStatusAfterCursor(
            @Param("duplicateIncidentId") Long duplicateIncidentId,
            @Param("status") CandidateStatus status,
            @Param("score") double score,
            @Param("id") Long id,
            Limit limit);

    /** Todos los candidatos PENDING ordenados por score desc, con paginación por cursor (spec 005). */
    List<DuplicateCandidate> findByStatusOrderByScoreDescIdDesc(CandidateStatus status, Limit limit);

    @Query("""
            select d from DuplicateCandidate d
            where d.status = :status
              and (d.score < :score or (d.score = :score and d.id < :id))
            order by d.score desc, d.id desc""")
    List<DuplicateCandidate> findByStatusAfterCursor(
            @Param("status") CandidateStatus status,
            @Param("score") double score,
            @Param("id") Long id,
            Limit limit);
}
