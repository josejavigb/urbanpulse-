package com.urbanpulse.backend.search.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "duplicate_candidates")
public class DuplicateCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "original_incident_id", nullable = false)
    private Long originalIncidentId;

    @Column(name = "duplicate_incident_id", nullable = false)
    private Long duplicateIncidentId;

    @Column(name = "similarity_score", nullable = false)
    private double similarityScore;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CandidateStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    protected DuplicateCandidate() {}

    public DuplicateCandidate(Long originalIncidentId, Long duplicateIncidentId, double similarityScore) {
        this.originalIncidentId = Objects.requireNonNull(originalIncidentId);
        this.duplicateIncidentId = Objects.requireNonNull(duplicateIncidentId);
        if (!Double.isFinite(similarityScore) || similarityScore < 0.0 || similarityScore > 1.0) {
            throw new IllegalArgumentException("similarityScore must be between 0.0 and 1.0");
        }
        this.similarityScore = similarityScore;
        this.status = CandidateStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Long getOriginalIncidentId() {
        return originalIncidentId;
    }

    public Long getDuplicateIncidentId() {
        return duplicateIncidentId;
    }

    public double getSimilarityScore() {
        return similarityScore;
    }

    public CandidateStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public void decide(CandidateStatus decision, String reason) {
        Objects.requireNonNull(decision);
        if (decision == CandidateStatus.PENDING) {
            throw new IllegalArgumentException("A candidate can only be confirmed or rejected");
        }
        if (status != CandidateStatus.PENDING) {
            throw new CandidateAlreadyDecidedException(id);
        }
        if (reason != null && reason.length() > 500) {
            throw new IllegalArgumentException("decisionReason must not exceed 500 characters");
        }
        this.status = decision;
        this.decisionReason = reason;
    }
}
