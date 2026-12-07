-- Medición de la consulta de StatusChangeService.resolutionDates (spec lifecycle/013, decisión 7; plan, paso 5).
-- La consulta es la que ejecuta Hibernate para StatusChangeRepository.findResolutionDatesAfter (log de
-- StatusChangeRepositoryIntegrationTest con logging.level.org.hibernate.SQL=debug), con sus dos parámetros cambiados
-- por variables de psql: :after (el incidentId tras el que empieza la página) y :lim (pageSize + 1). La consulta
-- anterior (join antes de agrupar) y su medición están en medicion.md.
--
-- Uso, sobre la copia restaurada (node scripts/volume-data/volume.mjs restore <N>):
--   docker compose exec -T postgres psql -U urbanpulse -d urbanpulse_bench -v after=0 -f - < medicion.sql

\set lim 1001
\pset pager off

\echo '== VACUUM ANALYZE'
-- Sin trabajadores paralelos: con 1.000.000, el VACUUM paralelo no cabe en el /dev/shm de 64 MB del contenedor
SET max_parallel_maintenance_workers = 0;
VACUUM ANALYZE status_changes, assignments;

select (select count(*) from status_changes) as status_changes,
       (select count(*) from assignments) as assignments,
       (select count(distinct incident_id) from status_changes) as incidents_with_changes;

\echo '== Primera página (after = 0, límite 1001): tres veces, cuenta la última (caché caliente)'
\o /dev/null
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;
\o
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;

\echo '== Página del final: el incidentId que deja 1.000 incidencias por delante'
select incident_id as after_end
from (select distinct incident_id from status_changes order by 1 desc offset 1000 limit 1) t \gset
\echo after_end = :after_end
\o /dev/null
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after_end
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after_end
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;
\o
EXPLAIN (ANALYZE, BUFFERS)
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
       (select a1_0.department_id from assignments a1_0
        where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
from status_changes sc1_0
where sc1_0.incident_id>:after_end
group by sc1_0.incident_id
order by sc1_0.incident_id
fetch first :lim rows only;

\echo '== Recorrido completo en páginas de 1.000 (la misma consulta; el token es el incidentId de la fila 1.000)'
DO $$
DECLARE
    v_after   bigint := 0;
    v_pages   int := 0;
    v_rows    bigint := 0;
    v_fetched int;
    v_last    bigint;
    v_start   timestamptz := clock_timestamp();
BEGIN
    LOOP
        WITH page AS (
            select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
                   min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end),
                   (select a1_0.department_id from assignments a1_0
                    where a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null)
            from status_changes sc1_0
            where sc1_0.incident_id>v_after
            group by sc1_0.incident_id
            order by sc1_0.incident_id
            fetch first 1001 rows only)
        SELECT count(*), (array_agg(incident_id ORDER BY incident_id))[1000] INTO v_fetched, v_last FROM page;
        v_pages := v_pages + 1;
        v_rows := v_rows + least(v_fetched, 1000);
        EXIT WHEN v_fetched <= 1000;
        v_after := v_last;
    END LOOP;
    RAISE NOTICE 'recorrido completo: % páginas, % filas, % ms', v_pages, v_rows,
        round(extract(epoch from clock_timestamp() - v_start) * 1000);
END $$;
