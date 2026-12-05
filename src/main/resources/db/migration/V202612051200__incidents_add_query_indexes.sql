-- Índices de las consultas de incidencias que recorrían la tabla entera (spec incidents/014, issue #195; decisión en
-- docs/specs/incidents/014-indices-de-consultas/resultados/decision.md). Con 100.000 incidencias o más, la bandeja
-- (C1), el mapa (C2) y los duplicados (C3) hacían Seq Scan y su coste crecía con la tabla. Cambio en incidents hecho
-- por P2, con revisión de P4 porque la bandeja y el mapa son de search.

-- Rango de prioridad que usan el ORDER BY de la bandeja y del mapa y el filtro de su cursor: URGENT 0, HIGH 1,
-- MEDIUM 2, LOW 3 y sin prioridad 4. Es una columna generada: PostgreSQL la calcula al escribir priority, la
-- aplicación nunca la escribe. Añadirla reescribe la tabla una vez.
alter table incidents add column priority_rank smallint generated always as (
    case priority when 'URGENT' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2 when 'LOW' then 3 else 4 end
    ) stored;

-- Bandeja (C1) y mapa (C2) con todos los estados (la bandeja del ADMIN y el mapa sin filtro de estado): el orden del
-- índice es el de la consulta, así que PostgreSQL lee solo las primeras filas sin ordenar.
create index incidents_priority_rank_created_idx on incidents (priority_rank, created_at, id);

-- Bandeja del OPERATOR y del TECHNICIAN, y mapa de las abiertas: el mismo orden solo sobre las incidencias abiertas
-- (el 27 % en la carga de volumen). Con el índice completo, PostgreSQL leería muchas cerradas para llenar la página.
-- El predicado es el mismo texto que el de los duplicados (C3) para que PostgreSQL pueda deducirlo.
create index incidents_open_priority_rank_created_idx on incidents (priority_rank, created_at, id)
    where status not in ('RESOLVED', 'CLOSED', 'REJECTED');

-- Duplicados (C3): incidencias abiertas en una caja de 100 m. Parcial, para que el plan genérico del mapa no lo use.
create index incidents_open_location_idx on incidents (latitude, longitude)
    where status not in ('RESOLVED', 'CLOSED', 'REJECTED');

-- Coste (1.000.000 de incidencias, resultados/decision.md): añadir la columna y los índices tarda unos 13 s; insertar
-- 10.000 incidencias pasa de 454 ms a 382 ms (dentro del ruido de la medición); los tres índices ocupan 57 MB.
