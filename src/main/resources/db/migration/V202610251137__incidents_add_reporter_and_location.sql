-- Quién reporta, de dónde viene la posición y su precisión (P2, spec incidents/003, RF03 y RF04).
-- Las columnas nacen nulas para poder rellenar las incidencias anteriores y se vuelven obligatorias después.

alter table incidents
    add column reporter_id     bigint,
    add column location_source varchar(255),
    add column accuracy_meters double precision;

-- Incidencias anteriores a la 003: mismo usuario que DevCurrentUserService (deuda D-06, id 1)
-- y origen desconocido (MANUAL). Deuda D-09.
update incidents set reporter_id = 1, location_source = 'MANUAL';

alter table incidents
    alter column reporter_id set not null,
    alter column location_source set not null,
    add constraint incidents_location_source_check check (location_source in ('GPS', 'MAP', 'MANUAL')),
    add constraint incidents_accuracy_meters_check check (accuracy_meters >= 0);
