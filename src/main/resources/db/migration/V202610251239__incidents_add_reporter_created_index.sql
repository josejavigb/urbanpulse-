-- Listado de mis incidencias (spec incidents/004, RF06): filtra por reporter_id y pagina por (created_at, id) descendente.

create index incidents_reporter_created_idx on incidents (reporter_id, created_at desc, id desc);
