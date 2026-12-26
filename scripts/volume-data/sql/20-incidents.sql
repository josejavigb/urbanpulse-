-- Incidencias generadas (spec incidents/010, "Datos"): qué es cada una, su camino por el ciclo de vida y en qué
-- instante ocurre cada paso. Escribe incidents y volume_incident_districts; el historial lo escribe 30-history.sql
-- con las tablas temporales de aquí.
--
-- Determinismo: random() se llama solo en vd_draws, en una sola pasada por generate_series en orden de g. Todo lo
-- demás sale de esos sorteos con órdenes explícitos (desempate por g), así que no depende del plan de ejecución.
-- Las proporciones del reparto son exactas: se ordena por un sorteo y se reparte por tramos (vd_shares).

begin;

do
$$
    begin
        if (select count(*) from categories) <> (select count(*) from vd_shares where list = 'categories')
            or exists (select 1
                       from vd_shares s
                       where s.list = 'categories'
                         and not exists (select 1 from categories c where c.name = s.key)) then
            raise exception 'Las categorías de Flyway no coinciden con las del reparto (scripts/volume-data/lib/distribution.mjs)';
        end if;
    end
$$;

-- Los 365 días anteriores a la fecha de referencia, numerados dentro de laborables y de fin de semana
create temp table vd_days as
select d,
       day,
       weekday,
       row_number() over (partition by weekday order by d) - 1 as idx,
       count(*) over (partition by weekday)                     as total
from (select d,
             p.reference_date - 365 + d                         as day,
             extract(isodow from p.reference_date - 365 + d) < 6 as weekday
      from vd_params p
               cross join generate_series(0, 364) as d) as days;

-- Todos los sorteos, en una sola pasada (ver la cabecera). u: uno por propiedad; gap y noise: uno por paso del camino
create temp table vd_draws as
select g,
       array [random(), random(), random(), random(), random(), random(), random(), random(),
           random(), random(), random(), random(), random(), random(), random(), random(),
           random(), random(), random(), random(), random(), random(), random(), random()] as u,
       array [random(), random(), random(), random(), random(), random(), random(), random(), random()] as gap,
       array [random(), random(), random(), random(), random(), random(), random(), random(), random()] as noise
from generate_series(1, :size) as g;
-- u[1] laborable · u[2] día · u[3] horario · u[4] hora · u[5] segundo · u[6] categoría · u[7] distrito
-- u[8] radio · u[9] ángulo · u[10] origen de la posición · u[11] precisión · u[12] ciudadano · u[13] estado
-- u[14] rechazo tras validar · u[15] prioridad · u[16] operador · u[17] técnico · u[18] técnico tras reabrir
-- u[19] cierre automático · u[20] reapertura · u[21] duplicado · u[22] original · u[23] decisión · u[24] similitud

-- Posición de cada incidencia (de 0 a 1) en las listas que se reparten por orden de un sorteo
create temp table vd_ranks as
select g,
       (row_number() over (order by u[1], g) - 0.5) / s.n  as f_weekday,
       (row_number() over (order by u[3], g) - 0.5) / s.n  as f_hours,
       (row_number() over (order by u[6], g) - 0.5) / s.n  as f_category,
       (row_number() over (order by u[7], g) - 0.5) / s.n  as f_district,
       (row_number() over (order by u[10], g) - 0.5) / s.n as f_source
from vd_draws
         cross join (select size::double precision as n from vd_params) as s;

-- Alta, categoría (con su departamento), distrito y origen de la posición
create temp table vd_base as
select dr.g,
       dr.u,
       dr.gap,
       dr.noise,
       (day.day + make_interval(hours => hr.hour, secs => floor(dr.u[5] * 3600)))::timestamp
           at time zone 'UTC'                as created_at,
       cat.id                                as category_id,
       cat.name                              as category_name,
       cat.department_id,
       dist.key                              as district,
       (dist.entry ->> 2)::double precision  as center_lat,
       (dist.entry ->> 3)::double precision  as center_lon,
       src.key                               as location_source
from vd_draws dr
         join vd_ranks r using (g)
         cross join vd_params p
         join vd_days day
              on day.weekday = (r.f_weekday < (p.distribution ->> 'weekdayShare')::double precision)
                  and day.idx = floor(dr.u[2] * day.total)
         cross join lateral (
    select (p.distribution #>> '{workingHours,0}')::integer as first_hour,
           (p.distribution #>> '{workingHours,1}')::integer as end_hour) as wh
         cross join lateral (
    -- En horario, de first_hour a end_hour; fuera, una de las otras horas del día
    select case
               when r.f_hours < (p.distribution ->> 'workingHoursShare')::double precision
                   then wh.first_hour + floor(dr.u[4] * (wh.end_hour - wh.first_hour))::integer
               else (array(select h from generate_series(0, 23) as h
                           where h < wh.first_hour or h >= wh.end_hour order by h))
                   [1 + floor(dr.u[4] * (24 - (wh.end_hour - wh.first_hour)))::integer]
               end as hour) as hr
         join vd_shares sc on sc.list = 'categories' and r.f_category >= sc.lo and r.f_category < sc.hi
         join categories cat on cat.name = sc.key
         join vd_shares dist on dist.list = 'districts' and r.f_district >= dist.lo and r.f_district < dist.hi
         join vd_shares src on src.list = 'locationSource' and r.f_source >= src.lo and r.f_source < src.hi;

-- Estado final: se ordena por antigüedad con algo de azar, así que las antiguas tienden a estar cerradas y las
-- recientes, abiertas; y se reparte por tramos en el orden de finalStatus
create temp table vd_final as
select x.g, s.key as final_status
from (select b.g,
             (row_number() over (
                 order by (p.distribution ->> 'ageWeight')::double precision
                              * extract(epoch from p.reference_at - b.created_at) / (365 * 86400)
                              + (1 - (p.distribution ->> 'ageWeight')::double precision) * b.u[13] desc,
                     b.g) - 0.5) / p.size as f
      from vd_base b
               cross join vd_params p) as x
         join vd_shares s on s.list = 'finalStatus' and x.f >= s.lo and x.f < s.hi;

-- Camino de cada incidencia. Las rechazadas, desde REPORTED o tras validar; de las cerradas, las justas para que el 4 %
-- de las que llegaron a RESOLVED se haya reabierto (las REOPENED más algunas cerradas después de reabrir)
create temp table vd_path as
with closed_reopen as (
    select greatest(0, round((p.distribution ->> 'reopenedShareOfResolved')::numeric
                                 * count(*) filter (where f.final_status in ('RESOLVED', 'REOPENED', 'CLOSED')))
        - count(*) filter (where f.final_status = 'REOPENED')) as target
    from vd_final f
             cross join vd_params p
    group by p.distribution),
     ordered as (
         select f.g,
                f.final_status,
                row_number() over (partition by f.final_status order by b.u[14], b.g) as rejected_rank,
                count(*) over (partition by f.final_status)                         as status_total,
                row_number() over (partition by f.final_status order by b.u[20], b.g) as reopen_rank
         from vd_final f
                  join vd_base b using (g))
select o.g,
       o.final_status,
       case
           when o.final_status = 'REJECTED' and (o.rejected_rank - 0.5) / o.status_total
               < (p.distribution ->> 'rejectedFromValidatedShare')::double precision
               then 'REJECTED_FROM_VALIDATED'
           when o.final_status = 'REJECTED' then 'REJECTED_FROM_REPORTED'
           when o.final_status = 'CLOSED' and o.reopen_rank <= c.target then 'CLOSED_AFTER_REOPEN'
           else o.final_status
           end as path
from ordered o
         cross join closed_reopen c
         cross join vd_params p;

-- Pasos de cada camino: acción, estados y ciclo de trabajo (2 después de una reapertura). Es la tabla de transiciones
-- de IncidentStatus, no un parámetro del reparto
create temp table vd_paths (path, step, action, from_status, to_status, cycle) as
values ('VALIDATED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('REJECTED_FROM_REPORTED', 1, 'REJECT', 'REPORTED', 'REJECTED', 1),
       ('REJECTED_FROM_VALIDATED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('REJECTED_FROM_VALIDATED', 2, 'REJECT', 'VALIDATED', 'REJECTED', 1),
       ('ASSIGNED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('ASSIGNED', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('IN_PROGRESS', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('IN_PROGRESS', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('IN_PROGRESS', 3, 'START', 'ASSIGNED', 'IN_PROGRESS', 1),
       ('RESOLVED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('RESOLVED', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('RESOLVED', 3, 'START', 'ASSIGNED', 'IN_PROGRESS', 1),
       ('RESOLVED', 4, 'RESOLVE', 'IN_PROGRESS', 'RESOLVED', 1),
       ('REOPENED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('REOPENED', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('REOPENED', 3, 'START', 'ASSIGNED', 'IN_PROGRESS', 1),
       ('REOPENED', 4, 'RESOLVE', 'IN_PROGRESS', 'RESOLVED', 1),
       ('REOPENED', 5, 'REOPEN', 'RESOLVED', 'REOPENED', 1),
       ('CLOSED', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('CLOSED', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('CLOSED', 3, 'START', 'ASSIGNED', 'IN_PROGRESS', 1),
       ('CLOSED', 4, 'RESOLVE', 'IN_PROGRESS', 'RESOLVED', 1),
       ('CLOSED', 5, 'CLOSE', 'RESOLVED', 'CLOSED', 1),
       ('CLOSED_AFTER_REOPEN', 1, 'VALIDATE', 'REPORTED', 'VALIDATED', 1),
       ('CLOSED_AFTER_REOPEN', 2, 'ASSIGN', 'VALIDATED', 'ASSIGNED', 1),
       ('CLOSED_AFTER_REOPEN', 3, 'START', 'ASSIGNED', 'IN_PROGRESS', 1),
       ('CLOSED_AFTER_REOPEN', 4, 'RESOLVE', 'IN_PROGRESS', 'RESOLVED', 1),
       ('CLOSED_AFTER_REOPEN', 5, 'REOPEN', 'RESOLVED', 'REOPENED', 1),
       ('CLOSED_AFTER_REOPEN', 6, 'ASSIGN', 'REOPENED', 'ASSIGNED', 2),
       ('CLOSED_AFTER_REOPEN', 7, 'START', 'ASSIGNED', 'IN_PROGRESS', 2),
       ('CLOSED_AFTER_REOPEN', 8, 'RESOLVE', 'IN_PROGRESS', 'RESOLVED', 2),
       ('CLOSED_AFTER_REOPEN', 9, 'CLOSE', 'RESOLVED', 'CLOSED', 2);

-- Plan de cada incidencia: quién la reporta y quién la trabaja, prioridad, posición y textos
create temp table vd_plan as
with prioritized as (
    -- La prioridad la pone el operador al validar: solo las que pasan por VALIDATED
    select pa.g,
           (row_number() over (order by b.u[15], b.g) - 0.5) / count(*) over () as f
    from vd_path pa
             join vd_base b using (g)
    where pa.path not in ('REPORTED', 'REJECTED_FROM_REPORTED')),
     pools as (
         select (select count(*) from vd_citizens)    as citizens,
                (select count(*) from vd_operators)   as operators,
                -- El ciudadano del perfil dev reporta exactamente devCitizenIncidents, repartidas por todo el rango de g
                (p.distribution #>> '{users,devCitizenIncidents}')::integer                as dev_total,
                p.size / (p.distribution #>> '{users,devCitizenIncidents}')::integer         as dev_step,
                (p.distribution ->> 'districtRadiusMeters')::double precision               as radius
         from vd_params p)
select b.g,
       b.created_at,
       b.category_id,
       b.category_name,
       b.department_id,
       b.district,
       pa.final_status,
       pa.path,
       case
           when b.g % pools.dev_step = 0 and b.g / pools.dev_step <= pools.dev_total then dev.id
           else citizen.id
           end                                                                         as reporter_id,
       operator.id                                                                     as operator_id,
       technician.id                                                                   as technician_id,
       second_technician.id                                                            as second_technician_id,
       pr.key                                                                          as priority,
       round((b.center_lat + pos.r * cos(pos.angle) / 111320)::numeric, 6)::double precision
                                                                                       as latitude,
       round((b.center_lon + pos.r * sin(pos.angle) / (111320 * cos(radians(b.center_lat))))::numeric,
             6)::double precision                                                      as longitude,
       b.location_source,
       case when b.location_source = 'GPS' then round((3 + 27 * b.u[11])::numeric, 1)::double precision end
                                                                                       as accuracy_meters,
       b.category_name || ' en ' || b.district || ' (n.º ' || b.g || ')'               as title,
       b.u,
       b.gap,
       b.noise
from vd_base b
         join vd_path pa using (g)
         cross join pools
         cross join vd_dev_citizen dev
         cross join lateral (
    select pools.radius * sqrt(b.u[8]) as r,
           2 * pi() * b.u[9]          as angle) as pos
         join vd_citizens citizen on citizen.idx = floor(b.u[12] * pools.citizens)
         join vd_operators operator on operator.idx = floor(b.u[16] * pools.operators)
         -- Los técnicos, entre los del departamento de la categoría, que es el de la asignación (spec lifecycle/010)
         join vd_technicians technician
              on technician.department_id = b.department_id and technician.idx = floor(b.u[17] * technician.total)
         join vd_technicians second_technician
              on second_technician.department_id = b.department_id
                  and second_technician.idx = floor(b.u[18] * second_technician.total)
         left join prioritized pz using (g)
         left join vd_shares pr on pr.list = 'priority' and pz.f >= pr.lo and pz.f < pr.hi;

-- Duración de cada paso, en horas, dentro del tramo de gapHours de su acción
create temp table vd_steps_raw as
select pl.g,
       ps.step,
       ps.action,
       ps.from_status,
       ps.to_status,
       ps.cycle,
       (p.distribution #>> array ['gapHours', ps.action, '0'])::double precision
           + ((p.distribution #>> array ['gapHours', ps.action, '1'])::double precision
           - (p.distribution #>> array ['gapHours', ps.action, '0'])::double precision) * pl.gap[ps.step] as gap_hours
from vd_plan pl
         join vd_paths ps on ps.path = pl.path
         cross join vd_params p;

-- Cierre automático: el 40 % de las cerradas, entre las que caben el plazo y la espera hasta la tarea de las 3:00 antes
-- de la fecha de referencia. Si alguna no cabe, se acorta toda su historia en proporción para que acabe antes
create temp table vd_timing as
with step_sums as (
    select g,
           sum(gap_hours)                                  as total_hours,
           sum(gap_hours) filter (where action <> 'CLOSE') as before_close_hours
    from vd_steps_raw
    group by g),
     sums as (
         select pl.g,
                pl.path,
                pl.u[19]                                                         as auto_draw,
                extract(epoch from p.reference_at - pl.created_at) / 3600 * 0.95 as room_hours,
                coalesce(ss.total_hours, 0)                                      as total_hours,
                coalesce(ss.before_close_hours, 0)                               as before_close_hours
         from vd_plan pl
                  cross join vd_params p
                  left join step_sums ss using (g)),
     eligible as (
         select su.g,
                row_number() over (order by su.auto_draw, su.g) as auto_rank
         from sums su
                  cross join vd_params p
         where su.path in ('CLOSED', 'CLOSED_AFTER_REOPEN')
           and su.before_close_hours + ((p.distribution ->> 'autoCloseDays')::integer + 1) * 24 < su.room_hours),
     target as (
         select round((p.distribution ->> 'autoCloseShare')::numeric * count(*)) as auto_total
         from vd_plan pl
                  cross join vd_params p
         where pl.path in ('CLOSED', 'CLOSED_AFTER_REOPEN')
         group by p.distribution)
select su.g,
       coalesce(e.auto_rank <= t.auto_total, false) as auto_close,
       case
           when coalesce(e.auto_rank <= t.auto_total, false) or su.total_hours <= su.room_hours then 1.0
           else su.room_hours / su.total_hours
           end                                      as scale
from sums su
         cross join target t
         left join eligible e using (g);

-- Instante de cada paso. El cierre automático ocurre en la primera ejecución de la tarea (a autoCloseHourUtc) en la que
-- la incidencia lleva autoCloseDays resuelta
create temp table vd_steps as
with timed as (
    select s.*,
           pl.created_at + make_interval(secs => tm.scale * 3600
               * sum(s.gap_hours) over (partition by s.g order by s.step)) as planned_at,
           tm.auto_close
    from vd_steps_raw s
             join vd_plan pl using (g)
             join vd_timing tm using (g)),
     with_previous as (
         select t.*, lag(t.planned_at) over (partition by t.g order by t.step) as previous_at
         from timed t)
select w.g,
       w.step,
       w.action,
       w.from_status,
       w.to_status,
       w.cycle,
       w.auto_close and w.action = 'CLOSE' as automatic,
       case
           when w.auto_close and w.action = 'CLOSE' then
               -- La ejecución de ese día si llega a tiempo; si no, la del día siguiente
               (select min(run_at)
                from (select date_trunc('day', due.at) + make_interval(
                        days => days.n, hours => (p.distribution ->> 'autoCloseHourUtc')::integer) as run_at
                      from generate_series(0, 1) as days(n)) as runs
                where run_at >= due.at)
           else w.planned_at
           end                             as at
from with_previous w
         cross join vd_params p
         cross join lateral (
    select w.previous_at + make_interval(days => (p.distribution ->> 'autoCloseDays')::integer) as at) as due;

create temp table vd_priority_change as
select v.g,
       v.at + least(interval '10 minutes', (coalesce(nxt.at, p.reference_at) - v.at) / 2) as at
from vd_steps v
         join vd_plan pl using (g)
         cross join vd_params p
         left join vd_steps nxt on nxt.g = v.g and nxt.step = v.step + 1
where v.action = 'VALIDATE'
  and pl.priority is not null;

insert into incidents (id, title, description, latitude, longitude, normalized_address, status, priority, created_at,
                       updated_at, reporter_id, location_source, accuracy_meters, category_id)
select pl.g,
       pl.title,
       'Incidencia generada por la carga de datos de volumen (spec incidents/010).',
       pl.latitude,
       pl.longitude,
       null,
       pl.final_status,
       pl.priority,
       pl.created_at,
       greatest(pl.created_at, last_step.at, pc.at),
       pl.reporter_id,
       pl.location_source,
       pl.accuracy_meters,
       pl.category_id
from vd_plan pl
         left join (select g, max(at) as at from vd_steps group by g) as last_step using (g)
         left join vd_priority_change pc using (g)
order by pl.g;

-- Un reporte por incidencia, con su mismo id y lo que aportó el ciudadano (spec incidents/018, ADR-0029)
insert into reports (id, incident_id, reporter_id, title, description, category_id, latitude, longitude,
                     location_source, accuracy_meters, normalized_address, created_at)
select id, id, reporter_id, title, description, category_id, latitude, longitude,
       location_source, accuracy_meters, normalized_address, created_at
from incidents
order by id;

insert into volume_incident_districts (incident_id, district)
select g, district
from vd_plan
order by g;

commit;
