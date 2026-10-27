CREATE TABLE duplicate_candidates (
    id UUID PRIMARY KEY,
    original_incident_id BIGINT NOT NULL,
    duplicate_incident_id BIGINT NOT NULL,
    similarity_score DOUBLE PRECISION NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    decision_reason VARCHAR(500),
    CONSTRAINT duplicate_candidates_score_check CHECK (similarity_score BETWEEN 0.0 AND 1.0),
    CONSTRAINT duplicate_candidates_status_check CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED'))
);
