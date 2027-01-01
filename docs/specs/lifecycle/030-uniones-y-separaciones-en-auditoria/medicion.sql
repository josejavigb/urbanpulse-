-- Medición de las uniones y separaciones (spec lifecycle/030, paso 4 del plan). Cómo lanzarla, en medicion.md.
-- Se ejecuta en la base que deja medicion.sql de la spec 024, con todas las migraciones menos la de esta spec.
\set ON_ERROR_STOP on
\pset footer off

-- 5.000 uniones de incidencias sin asignar y 1.000 separaciones, cada una con su validación
insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid, actor_id, actor_role,
                          from_status, to_status, payload)
select gen_random_uuid(), 'INCIDENT_MERGED', 1, max(occurred_at) + interval '1 hour', now(),
       md5('incident-' || i + 1)::uuid, 7, 'OPERATOR', null, null,
       jsonb_build_object('relatedIncidentUuid', md5('incident-' || i)::uuid)
from generate_series(20, 100000, 20) i join audit_events on incident_uuid = md5('incident-' || i)::uuid
group by i
union all
select gen_random_uuid(), 'INCIDENT_SPLIT', 1, at, now(), md5('incident-' || i)::uuid, 7, 'OPERATOR', null, null,
       jsonb_build_object('relatedIncidentUuid', md5('split-' || i)::uuid)
from (select i, timestamptz '2026-01-01' + i * interval '5 minutes' as at from generate_series(1, 100000, 100) i) s
union all
select gen_random_uuid(), 'INCIDENT_VALIDATED', 1, timestamptz '2026-01-01' + i * interval '5 minutes' + interval '3 hours',
       now(), md5('split-' || i)::uuid, 7, 'OPERATOR', 'REPORTED', 'VALIDATED', '{}'
from generate_series(1, 100000, 100) i;
vacuum analyze audit_events;

-- Los periodos, como los calculaba el servicio y como los calcula ahora. %1$s y %2$s: una incidencia o todas
create temporary table periods_sql (version text, sql text);
insert into periods_sql values ('antes', $$
    insert into incident_state_periods (event_id, incident_uuid, status, entered_at, left_at)
    select event_id, incident_uuid, status, occurred_at, next_at
    from (select event_id, incident_uuid, occurred_at, coalesce(to_status, 'REPORTED') as status,
                 lead(occurred_at) over w as next_at, lead(from_status) over w as next_from
          from audit_events
          where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status) and %1$s
          window w as (partition by incident_uuid order by occurred_at, event_id)) changes
    where next_from = status$$),
('después', $$
    insert into incident_state_periods (event_id, incident_uuid, status, entered_at, left_at, ended_by_merge)
    select event_id, incident_uuid, status, occurred_at, next_at, next_is_merge
    from (select event_id, incident_uuid, occurred_at, status, lead(occurred_at) over w as next_at,
                 lead(from_status) over w as next_from, lead(is_merge) over w as next_is_merge
          from (select event_id, incident_uuid, occurred_at, from_status,
                       coalesce(to_status, 'REPORTED') as status, false as is_merge
                from audit_events
                where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status) and %1$s
                union all
                select event_id, related_incident_uuid, occurred_at, null,
                       case when type = 'INCIDENT_SPLIT' then 'REPORTED' end, type = 'INCIDENT_MERGED'
                from audit_events
                where related_incident_uuid is not null and type in ('INCIDENT_MERGED', 'INCIDENT_SPLIT')
                  and %2$s) changes
          window w as (partition by incident_uuid order by occurred_at, event_id)) ordered_changes
    where status is not null and (next_from = status or next_is_merge)$$);

-- Repite una sentencia y da la mediana y el p95 en ms. Con $1, una incidencia distinta cada vez
create function pg_temp.measure(what text, sentence text, times int) returns table (operacion text, mediana_ms numeric, p95_ms numeric)
    language plpgsql as $$
declare
    started timestamptz;
    taken numeric[];
begin
    for n in 1..times loop
        started := clock_timestamp();
        execute sentence using md5('incident-' || n * 20)::uuid;
        taken := taken || (extract(epoch from clock_timestamp() - started) * 1000)::numeric;
    end loop;
    return query select what, round(percentile_cont(0.5) within group (order by t)::numeric, 2),
                        round(percentile_cont(0.95) within group (order by t)::numeric, 2) from unnest(taken) t;
end;
$$;

-- Lo que hace el servicio con un cambio de estado: guardar el evento, sumar los contadores y rehacer los periodos
create function pg_temp.save_event(incident uuid, used_version text) returns void language plpgsql as $$
declare
    event uuid := gen_random_uuid();
begin
    insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid, actor_id, actor_role,
                              from_status, to_status, payload)
    values (event, 'INCIDENT_ASSIGNED', 1, now(), now(), incident, 7, 'OPERATOR', 'VALIDATED', 'ASSIGNED', '{}');
    insert into activity_by_day select cast(occurred_at at time zone 'Europe/Madrid' as date), type, 1
    from audit_events where event_id = event
    on conflict (day, type) do update set action_count = activity_by_day.action_count + 1;
    insert into staff_activity_by_day select cast(occurred_at at time zone 'Europe/Madrid' as date), actor_id, 1
    from audit_events where event_id = event
    on conflict (day, actor_id) do update set action_count = staff_activity_by_day.action_count + 1;
    perform pg_advisory_xact_lock(hashtextextended(incident::text, 0));
    delete from incident_state_periods where incident_uuid = incident;
    execute (select format(sql, 'incident_uuid = $1', 'related_incident_uuid = $1') from periods_sql
             where version = used_version) using incident;
end;
$$;

\set history 'select e.*, t.detail from audit_events e left join audit_event_texts t on t.event_id = e.event_id where '
\set last_page ' order by e.occurred_at desc, e.event_id desc limit 21'
\set by_one :history 'e.incident_uuid = $1' :last_page
\set by_both :history '(e.incident_uuid = $1 or e.related_incident_uuid = $1)' :last_page
\set durations 'select status, percentile_cont(0.5) within group (order by seconds), percentile_cont(0.9) within group (order by seconds), count(*) from (select status, cast(extract(epoch from left_at - entered_at) as double precision) as seconds from incident_state_periods where left_at >= ''2026-01-01 00:00+01'' and left_at < ''2027-01-01 00:00+01'' '
\set by_status ') p group by status'
\set durations_before :durations :by_status
\set durations_after :durations 'and not ended_by_merge' :by_status
select format(sql, 'true', 'true') as rebuild_before from periods_sql where version = 'antes' \gset
select format(sql, 'true', 'true') as rebuild_after from periods_sql where version = 'después' \gset

\echo '=== Antes ==='
delete from incident_state_periods;
select * from pg_temp.measure('calcular todos los periodos', :'rebuild_before', 1);
vacuum full analyze incident_state_periods;
select * from pg_temp.measure('historia de una incidencia', :'by_one', 1000);
select * from pg_temp.measure('mediana y p90, un año', :'durations_before', 20);
begin;
select * from pg_temp.measure('guardar un cambio de estado', 'select pg_temp.save_event($1, ''antes'')', 1000);
rollback;

\echo '=== La migración ==='
\timing on
\i /migraciones/V202701011200__audit_related_incident.sql
\timing off
vacuum analyze audit_events;

\echo '=== Después ==='
delete from incident_state_periods;
select * from pg_temp.measure('calcular todos los periodos', :'rebuild_after', 1);
vacuum full analyze incident_state_periods;
select * from pg_temp.measure('historia, por los dos UUID', :'by_both', 1000);
select * from pg_temp.measure('mediana y p90, un año', :'durations_after', 20);
begin;
select * from pg_temp.measure('guardar un cambio de estado', 'select pg_temp.save_event($1, ''después'')', 1000);
rollback;
select pg_size_pretty(pg_relation_size('ix_audit_events_related_incident')) as indice_nuevo,
       (select count(*) from audit_events) as eventos,
       (select count(*) from incident_state_periods) as periodos,
       (select count(*) from incident_state_periods where ended_by_merge) as cortados_por_una_union;

\echo '=== Después, sin el índice nuevo ==='
drop index ix_audit_events_related_incident;
select * from pg_temp.measure('historia, por los dos UUID', :'by_both', 20);
begin;
select * from pg_temp.measure('guardar un cambio de estado', 'select pg_temp.save_event($1, ''después'')', 20);
rollback;
