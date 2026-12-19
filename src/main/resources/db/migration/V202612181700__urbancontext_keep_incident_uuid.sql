-- Identidad recibida por evento, sin consultar P2 ni reconstruir contextos históricos.
alter table urban_contexts add column incident_uuid uuid;
