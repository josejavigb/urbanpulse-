-- Historial de las incidencias generadas (spec incidents/010, "Datos"): status_changes, assignments y
-- priority_changes, a partir de los pasos de 20-incidents.sql. Cada fila es la que dejaría lifecycle al hacer esa
-- acción: el actor con su rol, el motivo donde es obligatorio y la asignación activa hasta que otra la sustituye.

begin;

-- Quién hace cada paso y con qué motivo. La reapertura la hace el propio ciudadano; el cierre automático no tiene
-- actor ("Sistema") y su motivo es el de lifecycle (StatusChangeService.closeResolvedByDeadline)
create temp table vd_changes as
select row_number() over (order by s.g, s.step) as id,
       s.g,
       s.step,
       s.action,
       s.from_status,
       s.to_status,
       s.cycle,
       s.automatic,
       s.at,
       case
           when s.automatic then null
           when s.action in ('VALIDATE', 'REJECT', 'ASSIGN', 'CLOSE') then pl.operator_id
           when s.action in ('START', 'RESOLVE') and s.cycle = 1 then pl.technician_id
           when s.action in ('START', 'RESOLVE') then pl.second_technician_id
           when s.action = 'REOPEN' then pl.reporter_id
           end as actor_id,
       case s.action
           when 'VALIDATE' then 'Incidencia comprobada'
           when 'REJECT' then 'No corresponde a un servicio municipal'
           when 'ASSIGN' then 'Asignada al departamento de su categoría'
           when 'RESOLVE' then 'Trabajo terminado'
           when 'REOPEN' then 'El problema ha vuelto a aparecer'
           when 'CLOSE' then case
                                 when s.automatic then 'Cierre automático por plazo: '
                                     || (p.distribution ->> 'autoCloseDays') || ' días resuelta sin reabrir'
               end
           end as reason
from vd_steps s
         join vd_plan pl using (g)
         cross join vd_params p;

insert into status_changes (id, incident_id, actor_id, from_status, to_status, reason, created_at)
select id, g, actor_id, from_status, to_status, reason, at
from vd_changes
order by id;

-- Una asignación por cada paso a ASSIGNED, al departamento de la categoría. El técnico es quien hace el :start de ese
-- ciclo; la asignación termina solo cuando la sustituye la siguiente (spec lifecycle/002), así que la última sigue
-- activa también en las cerradas
insert into assignments (id, incident_id, department_id, technician_id, assigned_by, started_at, ended_at)
select row_number() over (order by a.g, a.step),
       a.g,
       pl.department_id,
       st.actor_id,
       a.actor_id,
       a.at,
       lead(a.at) over (partition by a.g order by a.step)
from vd_changes a
         join vd_plan pl using (g)
         left join vd_changes st on st.g = a.g and st.cycle = a.cycle and st.action = 'START'
where a.action = 'ASSIGN'
order by a.g, a.step;

-- La prioridad inicial, que pone el operador que la valida
insert into priority_changes (id, incident_id, actor_id, old_priority, new_priority, reason, created_at)
select row_number() over (order by pc.g),
       pc.g,
       pl.operator_id,
       null,
       pl.priority,
       'Prioridad inicial al validarla',
       pc.at
from vd_priority_change pc
         join vd_plan pl using (g)
order by pc.g;

commit;
