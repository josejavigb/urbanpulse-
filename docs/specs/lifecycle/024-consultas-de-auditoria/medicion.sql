-- Medición de los índices por incidencia (spec lifecycle/024, paso 3 del plan). Cómo lanzarla, en medicion.md.
-- Se ejecuta en una base nueva y vacía, con las migraciones del servicio ya aplicadas, salvo la de índices.
\set ON_ERROR_STOP on
\timing off

-- 100.000 incidencias en un año, con su alta y de 2 a 6 acciones más. La mitad, además, con una petición de información.
create temporary table steps (step int, type text, from_status text, to_status text);
insert into steps values
    (0, 'INCIDENT_CREATED', null, null),
    (1, 'INCIDENT_VALIDATED', 'REPORTED', 'VALIDATED'),
    (2, 'INCIDENT_PRIORITY_CHANGED', null, null),
    (3, 'INCIDENT_ASSIGNED', 'VALIDATED', 'ASSIGNED'),
    (4, 'INCIDENT_STARTED', 'ASSIGNED', 'IN_PROGRESS'),
    (5, 'INCIDENT_RESOLVED', 'IN_PROGRESS', 'RESOLVED'),
    (6, 'INCIDENT_CLOSED', 'RESOLVED', 'CLOSED');

-- El orden por fecha mezcla las incidencias en el disco, como al recibirlas de verdad
insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid,
                          actor_id, actor_role, actor_name, from_status, to_status, payload)
select md5('event-' || i || '-' || step)::uuid, type, 1, at, at, md5('incident-' || i)::uuid,
       case when step = 0 then 1000 + i % 20000 else 1 + i % 50 end,
       case when step = 0 then 'CITIZEN' else 'OPERATOR' end,
       case when step = 0 then null else 'Persona ' || i % 50 end,
       from_status, to_status, '{}'::jsonb
from (select i, s.*,
             timestamptz '2025-12-01 00:00+01' + (i * 315.0 || ' seconds')::interval
                 + (step * (3600 + i % 90000) || ' seconds')::interval as at
      from generate_series(1, 100000) i
               join steps s on s.step <= 2 + i % 5
      union all
      select i, 7, 'INCIDENT_INFO_REQUESTED', null, null,
             timestamptz '2025-12-01 00:00+01' + (i * 315.0 + 60 || ' seconds')::interval
      from generate_series(1, 100000) i
      where i % 2 = 0) e
order by at, i, step;

insert into incident_state_periods (event_id, incident_uuid, status, entered_at, left_at)
select event_id, incident_uuid, status, occurred_at, next_at
from (select event_id, incident_uuid, occurred_at, coalesce(to_status, 'REPORTED') as status,
             lead(occurred_at) over w as next_at, lead(from_status) over w as next_from
      from audit_events
      where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status)
      window w as (partition by incident_uuid order by occurred_at, event_id)) changes
where next_from = status
order by occurred_at;

vacuum analyze audit_events;
vacuum analyze incident_state_periods;
select (select count(*) from audit_events) as events, (select count(*) from incident_state_periods) as periods;

-- Lo que hace cada cambio de estado con su incidencia: leer sus eventos y borrar sus periodos
select md5('incident-50004')::uuid as incident \gset

prepare read_events (uuid) as
select event_id, incident_uuid, status, occurred_at, next_at
from (select event_id, incident_uuid, occurred_at, coalesce(to_status, 'REPORTED') as status,
             lead(occurred_at) over w as next_at, lead(from_status) over w as next_from
      from audit_events
      where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status)
        and incident_uuid = $1
      window w as (partition by incident_uuid order by occurred_at, event_id)) changes
where next_from = status;
prepare delete_periods (uuid) as delete from incident_state_periods where incident_uuid = $1;

-- Lo que cuesta mantener los índices: 20.000 filas nuevas en cada tabla. Se deshace siempre
create function pg_temp.insert_events() returns void language sql as $$
    insert into audit_events (event_id, type, version, occurred_at, received_at, incident_uuid, payload)
    select gen_random_uuid(), 'INCIDENT_CREATED', 1, now(), now(), gen_random_uuid(), '{}'::jsonb
    from generate_series(1, 20000);
$$;
create function pg_temp.insert_periods() returns void language sql as $$
    insert into incident_state_periods
    select gen_random_uuid(), gen_random_uuid(), 'REPORTED', now(), now() from generate_series(1, 20000);
$$;

\echo '=== SIN ÍNDICES ==='
\ir medicion-consultas.sql
\echo '=== CON ÍNDICES ==='
create index ix_audit_events_incident on audit_events (incident_uuid, occurred_at, event_id);
create index ix_incident_state_periods_incident on incident_state_periods (incident_uuid);
\ir medicion-consultas.sql
select relname, pg_size_pretty(pg_relation_size(oid)) as size from pg_class
where relname in ('audit_events', 'incident_state_periods', 'ix_audit_events_incident',
                  'ix_incident_state_periods_incident') order by relname;
