-- Índices de las consultas de incidencias que recorrían la tabla entera (spec incidents/014, issue #195; decisión en
-- docs/specs/incidents/014-indices-de-consultas/resultados/decision.md). Con 100.000 incidencias o más, la bandeja
-- (C1), el mapa (C2) y los duplicados (C3) hacían Seq Scan y su coste crecía con la tabla. Cambio en incidents hecho
-- por P2 y revisado por P4, porque la bandeja y el mapa son de search.

-- Rango de prioridad que usan el ORDER BY de la bandeja y del mapa y el filtro de su cursor: URGENT 0, HIGH 1,
-- MEDIUM 2, LOW 3 y sin prioridad 4. Es una columna generada: PostgreSQL la calcula al escribir priority, la
-- aplicación nunca la escribe. Añadirla reescribe la tabla una vez.
alter table incidents add column priority_rank smallint generated always as (
    case priority when 'URGENT' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2 when 'LOW' then 3 else 4 end
    ) stored;

-- Bandeja (C1) y mapa (C2): el orden del índice es el de la consulta, así que PostgreSQL lee solo las primeras filas
-- sin ordenar.
create index incidents_priority_rank_created_idx on incidents (priority_rank, created_at, id);

-- Duplicados (C3) y filtro por fechas de la bandeja: ventana de 30 días sobre created_at.
create index incidents_created_idx on incidents (created_at);

-- A prueba (paso 6 de la spec incidents/014): C2 con la caja del centro. Se queda solo si cumple el criterio 4 en
-- 100.000 incidencias o más; si no, sale de esta migración.
create index incidents_lat_lon_idx on incidents (latitude, longitude);
