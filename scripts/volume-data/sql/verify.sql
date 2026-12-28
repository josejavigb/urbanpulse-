-- Reglas del dominio que la base no comprueba (spec incidents/010, capa 2 y "Reglas que comprueba verify"). Cada
-- consulta devuelve los ids que incumplen su regla; al final sale una línea por regla con el número de filas que la
-- incumplen y hasta 5 ejemplos: regla|nombre|filas|ejemplos. La fecha de referencia sale de dataset_info.

set client_min_messages = warning;
set timezone = 'UTC';

create temp table vd_window as
select reference_date - 365 as starts_at, reference_date::timestamp at time zone 'UTC' as ends_at
from dataset_info;

create temp table vd_violations (rule integer, id text);

-- 1. El último cambio coincide con el estado actual (sin cambios, REPORTED), cada cambio sale del estado en que dejó la
-- incidencia el anterior (el primero, de REPORTED) y cada transición es válida: la tabla de IncidentStatus más las dos
-- que guarda lifecycle sin cambiar el estado (solicitar información y reasignar)
insert into vd_violations
with ordered as (
    select sc.*,
           lag(sc.to_status) over (partition by sc.incident_id order by sc.created_at, sc.id) as previous_to,
           row_number() over (partition by sc.incident_id order by sc.created_at desc, sc.id desc) as from_last
    from status_changes sc)
select 1, 'status_change ' || o.id
from ordered o
where o.from_status <> coalesce(o.previous_to, 'REPORTED')
   or (o.from_status, o.to_status) not in (('REPORTED', 'VALIDATED'), ('REPORTED', 'REJECTED'), ('REPORTED', 'REPORTED'),
                                           ('VALIDATED', 'REJECTED'), ('VALIDATED', 'ASSIGNED'),
                                           ('ASSIGNED', 'REJECTED'), ('ASSIGNED', 'IN_PROGRESS'),
                                           ('ASSIGNED', 'ASSIGNED'), ('IN_PROGRESS', 'ASSIGNED'),
                                           ('IN_PROGRESS', 'RESOLVED'), ('RESOLVED', 'CLOSED'),
                                           ('RESOLVED', 'REOPENED'), ('REOPENED', 'ASSIGNED'))
union all
select 1, 'incident ' || i.id
from incidents i
         left join ordered o on o.incident_id = i.id and o.from_last = 1
where i.status <> coalesce(o.to_status, 'REPORTED');

-- 2. Las fechas van hacia delante (alta, cambios, asignaciones y avisos) y caen en los 12 meses anteriores a la fecha de
-- referencia
insert into vd_violations
select 2, 'incident ' || i.id
from incidents i
         cross join vd_window w
where i.created_at < w.starts_at
   or i.created_at >= w.ends_at
union all
select 2, 'status_change ' || sc.id
from (select sc.*, lag(sc.created_at) over (partition by sc.incident_id order by sc.id) as previous_at
      from status_changes sc) as sc
         join incidents i on i.id = sc.incident_id
         cross join vd_window w
where sc.created_at <= coalesce(sc.previous_at, i.created_at)
   or sc.created_at >= w.ends_at
union all
select 2, 'assignment ' || a.id
from assignments a
         join incidents i on i.id = a.incident_id
         cross join vd_window w
where a.started_at <= i.created_at
   or a.ended_at <= a.started_at
   or a.started_at >= w.ends_at
   or a.ended_at >= w.ends_at
union all
select 2, 'notification ' || n.id
from notifications n
         join incidents i on i.id = n.incident_id
         cross join vd_window w
where n.created_at <= i.created_at
   or n.created_at >= w.ends_at;

-- 3. Toda incidencia que ha pasado por ASSIGNED tiene exactamente una asignación activa, también las cerradas: una
-- asignación solo termina cuando la sustituye otra (spec lifecycle/002). Las que nunca se asignaron no tienen ninguna.
-- Las que están en IN_PROGRESS tienen técnico
insert into vd_violations
select 3, 'incident ' || i.id
from incidents i
         left join lateral (select count(*) as active, bool_and(a.technician_id is not null) as with_technician
                            from assignments a
                            where a.incident_id = i.id
                              and a.ended_at is null) as a on true
where a.active <> case
                      when exists (select 1 from status_changes sc
                                   where sc.incident_id = i.id and sc.to_status = 'ASSIGNED') then 1
                      else 0 end
   or (i.status = 'IN_PROGRESS' and not coalesce(a.with_technician, false));

-- 4. El departamento de cada asignación es el de la categoría de la incidencia
insert into vd_violations
select 4, 'assignment ' || a.id
from assignments a
         join incidents i on i.id = a.incident_id
         left join categories c on c.id = i.category_id
where a.department_id is distinct from c.department_id;

-- 5. Quien reporta es un ciudadano. Cada cambio lo hace el personal con el rol de su acción (LifecycleAction), salvo la
-- reapertura, que también puede hacer el ciudadano que la reportó, y el cierre automático, sin actor ("Sistema").
-- De IN_PROGRESS a ASSIGNED llegan el operador, que reasigna, y el técnico, que devuelve (spec lifecycle/027)
insert into vd_violations
select 5, 'incident ' || i.id
from incidents i
         left join users u on u.id = i.reporter_id
where u.role is distinct from 'CITIZEN'
union all
select 5, 'status_change ' || sc.id
from status_changes sc
         join incidents i on i.id = sc.incident_id
         left join users u on u.id = sc.actor_id
where not case
              when sc.actor_id is null then sc.to_status = 'CLOSED' and sc.reason like 'Cierre automático por plazo%'
              when sc.to_status in ('IN_PROGRESS', 'RESOLVED') then u.role = 'TECHNICIAN'
              when sc.from_status = 'IN_PROGRESS' and sc.to_status = 'ASSIGNED' then u.role in ('OPERATOR', 'TECHNICIAN')
              when sc.to_status = 'REOPENED' then u.role = 'OPERATOR' or sc.actor_id = i.reporter_id
              else u.role = 'OPERATOR'
    end;

-- 6. Cada aviso es de quien reportó su incidencia y sale de un cambio de estado hecho por otro: la reapertura por el
-- propio ciudadano no genera aviso
insert into vd_violations
select 6, 'notification ' || n.id
from notifications n
         join incidents i on i.id = n.incident_id
where n.recipient_id <> i.reporter_id
   or not exists (select 1
                  from status_changes sc
                  where sc.incident_id = n.incident_id
                    and sc.created_at = n.created_at
                    and sc.actor_id is distinct from i.reporter_id);

-- 7. Los recuentos de cada tabla coinciden con los de dataset_info
insert into vd_violations
select 7, t.name || ': ' || t.actual || ' filas, dataset_info dice ' || coalesce(d.table_counts ->> t.name, 'nada')
from dataset_info d
         cross join lateral (values ('users', (select count(*) from users)),
                                    ('incidents', (select count(*) from incidents)),
                                    ('reports', (select count(*) from reports)),
                                    ('status_changes', (select count(*) from status_changes)),
                                    ('assignments', (select count(*) from assignments)),
                                    ('priority_changes', (select count(*) from priority_changes)),
                                    ('notifications', (select count(*) from notifications)),
                                    ('duplicate_candidates', (select count(*) from duplicate_candidates)),
                                    ('audit_logs', (select count(*) from audit_logs)),
                                    ('volume_incident_districts', (select count(*) from volume_incident_districts)))
    as t(name, actual)
where (d.table_counts ->> t.name)::bigint is distinct from t.actual;

-- 8. Cada incidencia tiene su reporte, con su mismo id, autor, texto, punto y fecha (spec incidents/018)
insert into vd_violations
select 8, 'incident ' || i.id
from incidents i
         left join reports r on r.id = i.id
where r.id is null
   or r.incident_id <> i.id
   or r.reporter_id <> i.reporter_id
   or r.title <> i.title
   or r.description is distinct from i.description
   or r.category_id is distinct from i.category_id
   or r.latitude <> i.latitude
   or r.longitude <> i.longitude
   or r.location_source <> i.location_source
   or r.accuracy_meters is distinct from i.accuracy_meters
   or r.created_at <> i.created_at;

\pset format unaligned
\pset tuples_only on
select r.rule || '|' || r.name || '|' || count(v.id) || '|'
           || coalesce(string_agg(v.id, ', ' order by v.id) filter (where v.position <= 5), '')
from (values (1, 'El último cambio coincide con el estado y las transiciones son válidas'),
             (2, 'Las fechas van hacia delante y caen en los 12 meses anteriores a la referencia'),
             (3, 'Una asignación activa si ha pasado por ASSIGNED, ninguna si no, y técnico en IN_PROGRESS'),
             (4, 'El departamento de la asignación es el de la categoría'),
             (5, 'Reporta un ciudadano y cada cambio lo hace el rol de su acción'),
             (6, 'Cada aviso es de quien reportó y sale de un cambio hecho por otro'),
             (7, 'Los recuentos coinciden con dataset_info'),
             (8, 'Cada incidencia tiene su reporte con su mismo id, autor, texto, punto y fecha')) as r(rule, name)
         left join (select rule, id, row_number() over (partition by rule order by id) as position
                    from vd_violations) as v on v.rule = r.rule
group by r.rule, r.name
order by r.rule;
