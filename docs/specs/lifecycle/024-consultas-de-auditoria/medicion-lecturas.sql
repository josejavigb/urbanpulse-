-- Medición de los índices de las consultas (spec lifecycle/024, paso 9 del plan). Cómo lanzarla, en medicion.md.
-- Se ejecuta en la base que deja medicion.sql. Las consultas son las del servicio, con un año o un mes de periodo.
\set ON_ERROR_STOP on
\pset footer off
set client_min_messages = warning;

drop index if exists ix_audit_events_occurred, ix_audit_events_actor, ix_incident_state_periods_left;

-- Los contadores, que medicion.sql no rellena
begin;
delete from activity_by_day;
delete from staff_activity_by_day;
insert into activity_by_day
select cast(occurred_at at time zone 'Europe/Madrid' as date), type, count(*) from audit_events group by 1, 2;
insert into staff_activity_by_day
select cast(occurred_at at time zone 'Europe/Madrid' as date), actor_id, count(*) from audit_events
where actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR') group by 1, 2;
commit;
-- Sin el hueco que dejan las reconstrucciones, para que la tabla ocupe lo mismo en cada medición
vacuum full incident_state_periods;
vacuum analyze;

create temporary table queries (n int, name text, sql text);
insert into queries
select n, name, 'select e.event_id, e.type, e.occurred_at, e.actor_name, t.detail from audit_events e '
    'left join audit_event_texts t on t.event_id = e.event_id ' || filter
    || ' order by e.occurred_at desc, e.event_id desc limit 21'
from (values
    (1, 'listado sin filtros', ''),
    (2, 'listado de un mes',
     'where e.occurred_at >= ''2026-03-01 00:00+01'' and e.occurred_at < ''2026-04-01 00:00+02'''),
    (3, 'listado, página intermedia',
     'where (e.occurred_at, e.event_id) < (timestamptz ''2026-06-01 00:00+02'', uuid ''80000000-0000-0000-0000-000000000000'')'),
    (4, 'listado de una persona del personal', 'where e.actor_id = 17'),
    (5, 'listado de un ciudadano', 'where e.actor_id = 1500'),
    (6, 'listado por tipo de acción', 'where e.type = ''INCIDENT_CLOSED''')) lists (n, name, filter);
insert into queries values
    (7, 'actividad por persona, un año', $$
        select s.actor_id, last.actor_role, last.actor_name, s.total
        from (select actor_id, sum(action_count) as total from staff_activity_by_day
              where day >= '2026-01-01' and day <= '2026-12-31' group by actor_id order by actor_id limit 21) s
        cross join lateral (select e.actor_role, e.actor_name from audit_events e where e.actor_id = s.actor_id
                            order by e.occurred_at desc, e.event_id desc limit 1) last
        order by s.actor_id$$),
    (10, 'actividad por tipo, un año', $$
        select day, type, sum(action_count) from activity_by_day
        where day >= '2026-01-01' and day <= '2026-12-31' group by 1, 2 order by 1, 2$$);
insert into queries
select n, name, format($$
        select status, percentile_cont(0.5) within group (order by seconds) / 3600,
               percentile_cont(0.9) within group (order by seconds) / 3600, count(*)
        from (select status, cast(extract(epoch from left_at - entered_at) as double precision) as seconds
              from incident_state_periods where left_at >= %L and left_at < %L) periods
        group by status order by status$$, start_at, end_at)
from (values (8, 'mediana y p90, un mes', '2026-03-01 00:00+01', '2026-04-01 00:00+02'),
             (9, 'mediana y p90, un año', '2026-01-01 00:00+01', '2027-01-01 00:00+01')) p (n, name, start_at, end_at);

-- De cada consulta cuenta la tercera ejecución
create function pg_temp.measure() returns table (consulta text, ms numeric, bloques bigint, lee text)
    language plpgsql as $$
declare
    q record;
    plan json;
begin
    for q in select * from queries order by n loop
        for i in 1..3 loop
            execute 'explain (analyze, buffers, format json) ' || q.sql into plan;
        end loop;
        consulta := q.name;
        ms := round((plan -> 0 ->> 'Execution Time')::numeric, 2);
        bloques := (plan -> 0 -> 'Plan' ->> 'Shared Hit Blocks')::bigint
            + (plan -> 0 -> 'Plan' ->> 'Shared Read Blocks')::bigint;
        -- La tabla entera o un índice. La de textos no cuenta: aquí está vacía
        select string_agg(distinct coalesce('entera: ' || m[1], m[2]), ', ') into lee
        from regexp_matches(plan::text,
            '"Node Type": "Seq Scan"[^{}]*?"Relation Name": "(?!audit_event_texts)([^"]+)"|"Index Name": "([^"]+)"', 'g') m;
        return next;
    end loop;
end;
$$;

\echo '=== 1. Sin índices nuevos ==='
select * from pg_temp.measure();
\echo '=== 2. Con audit_events (occurred_at, event_id) ==='
create index ix_audit_events_occurred on audit_events (occurred_at, event_id);
select * from pg_temp.measure();
\echo '=== 3. Con audit_events (actor_id, occurred_at, event_id), solo ==='
drop index ix_audit_events_occurred;
create index ix_audit_events_actor on audit_events (actor_id, occurred_at, event_id);
select * from pg_temp.measure();
\echo '=== 4. Con los dos de audit_events y incident_state_periods (status, left_at) ==='
create index ix_audit_events_occurred on audit_events (occurred_at, event_id);
create index ix_incident_state_periods_left on incident_state_periods (status, left_at);
select * from pg_temp.measure();
\echo '=== 5. Con los dos de audit_events y incident_state_periods (left_at) ==='
drop index ix_incident_state_periods_left;
create index ix_incident_state_periods_left on incident_state_periods (left_at);
select * from pg_temp.measure();

\echo '=== Lo que cuestan: insertar 20.000 filas, en ms (mediana de 5). Se deshace siempre ==='
create function pg_temp.insert_ms(statement text) returns numeric language plpgsql as $$
declare
    started timestamptz;
    times numeric[];
begin
    for i in 1..5 loop
        begin
            started := clock_timestamp();
            execute statement;
            times := times || (extract(epoch from clock_timestamp() - started) * 1000)::numeric;
            raise exception using errcode = 'UP001';
        exception when sqlstate 'UP001' then null;
        end;
    end loop;
    return (select round(percentile_cont(0.5) within group (order by t)::numeric) from unnest(times) t);
end;
$$;
create temporary table costs (tabla text, indices text, ms numeric);
\set events 'insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid, actor_id, payload) select gen_random_uuid(), ''INCIDENT_CREATED'', 1, now() + n * interval ''1 second'', now(), gen_random_uuid(), n % 50, ''{}''::jsonb from generate_series(1, 20000) n'
\set periods 'insert into incident_state_periods select gen_random_uuid(), gen_random_uuid(), ''REPORTED'', now(), now() + n * interval ''1 second'' from generate_series(1, 20000) n'
insert into costs values ('incident_state_periods', 'con (left_at)', pg_temp.insert_ms(:'periods'));
drop index ix_incident_state_periods_left;
insert into costs values ('incident_state_periods', 'sin él', pg_temp.insert_ms(:'periods'));
insert into costs values ('audit_events', 'con los dos', pg_temp.insert_ms(:'events'));
drop index ix_audit_events_actor;
insert into costs values ('audit_events', 'con (occurred_at, event_id)', pg_temp.insert_ms(:'events'));
drop index ix_audit_events_occurred;
insert into costs values ('audit_events', 'sin ellos', pg_temp.insert_ms(:'events'));
select * from costs;

vacuum analyze;
