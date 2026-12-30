-- Unir desde el candidato (spec search/016): MERGED cuando se unió desde él y OBSOLETE cuando una de sus incidencias
-- se absorbió. survivor_incident_id guarda la superviviente elegida, solo en MERGED.
ALTER TABLE duplicate_candidates DROP CONSTRAINT duplicate_candidates_status_check;
ALTER TABLE duplicate_candidates ADD CONSTRAINT duplicate_candidates_status_check
    CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED', 'MERGED', 'OBSOLETE'));

ALTER TABLE duplicate_candidates ADD COLUMN survivor_incident_id bigint;
ALTER TABLE duplicate_candidates ADD CONSTRAINT duplicate_candidates_survivor_check
    CHECK ((status = 'MERGED') = (survivor_incident_id IS NOT NULL)
       AND (survivor_incident_id IS NULL
            OR survivor_incident_id = original_incident_id
            OR survivor_incident_id = duplicate_incident_id));

-- Uniones y separaciones ya aplicadas a la tabla de resumen del panel: la entrega es al menos una vez y sumar o restar
-- reportes no es idempotente por sí mismo (spec search/016, criterios 9 y 10)
CREATE TABLE search_applied_events (
    event_key  varchar(100) NOT NULL PRIMARY KEY,
    applied_at timestamptz  NOT NULL
);
