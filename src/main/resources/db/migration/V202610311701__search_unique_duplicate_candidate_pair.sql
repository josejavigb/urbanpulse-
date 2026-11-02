CREATE UNIQUE INDEX duplicate_candidates_pair_unique
    ON duplicate_candidates (original_incident_id, duplicate_incident_id);
