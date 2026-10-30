package com.urbanpulse.backend.search.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Par de incidencias que el sistema considera posibles duplicados (spec search/005, search/006).
 * Estado inicial: PENDING. El operador confirma (CONFIRMED) o rechaza (REJECTED).
 */
@Entity
@Table(name = "duplicate_candidates")
public class DuplicateCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "original_incident_id", nullable = false)
    private Long originalIncidentId;

    @Column(name = "duplicate_incident_id", nullable = false)
    private Long duplicateIncidentId;

    /** Puntuación de similitud: 1.0 en el mismo punto, 0.5 en el radio máximo (100 m). */
    @Column(nullable = false)
    private double score;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CandidateStatus status = CandidateStatus.PENDING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    protected DuplicateCandidate() {}

    public DuplicateCandidate(Long originalIncidentId, Long duplicateIncidentId, double score) {
        this.originalIncidentId = originalIncidentId;
        this.duplicateIncidentId = duplicateIncidentId;
        this.score = score;
    }

    // --- Getters ---

    public Long getId() { return id; }
    public Long getOriginalIncidentId() { return originalIncidentId; }
    public Long getDuplicateIncidentId() { return duplicateIncidentId; }
    public double getScore() { return score; }
    public CandidateStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public Long getReviewedBy() { return reviewedBy; }

    // --- Acciones de dominio ---

    public void confirm(Long reviewerId) {
        this.status = CandidateStatus.CONFIRMED;
        this.reviewedAt = Instant.now();
        this.reviewedBy = reviewerId;
    }

    public void reject(Long reviewerId) {
        this.status = CandidateStatus.REJECTED;
        this.reviewedAt = Instant.now();
        this.reviewedBy = reviewerId;
    }
}

