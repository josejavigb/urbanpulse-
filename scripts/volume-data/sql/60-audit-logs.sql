-- Registro de auditoría de las incidencias generadas (spec incidents/010, "Datos"): una fila por cambio de estado y por
-- cambio de prioridad, con la acción, el detalle y el event_id único que guardaría identity. Los textos llevan los
-- estados, como los de LifecycleAudit antes de la spec lifecycle/027. audit_logs solo admite INSERT: aquí nunca se actualiza.

begin;

insert into audit_logs (id, event_id, actor_id, action, resource_type, resource_id, detail, occurred_at)
select row_number() over (order by e.occurred_at, e.kind, e.source_id),
       md5(e.kind || ':' || e.source_id)::uuid,
       e.actor_id,
       e.action,
       'INCIDENT',
       e.incident_id,
       e.detail,
       e.occurred_at
from (select 'status_changes'                                           as kind,
             c.id                                                       as source_id,
             c.actor_id,
             'INCIDENT_' || case c.action
                                when 'VALIDATE' then 'VALIDATED'
                                when 'REJECT' then 'REJECTED'
                                when 'ASSIGN' then 'ASSIGNED'
                                when 'START' then 'STARTED'
                                when 'RESOLVE' then 'RESOLVED'
                                when 'CLOSE' then 'CLOSED'
                                when 'REOPEN' then 'REOPENED'
                 end                                                    as action,
             c.g                                                        as incident_id,
             c.from_status || ' → ' || c.to_status
                 || case when c.action = 'ASSIGN' then '. Departamento: ' || pl.department_id else '' end
                 || coalesce('. Motivo: ' || c.reason, '')              as detail,
             c.at                                                       as occurred_at
      from vd_changes c
               join vd_plan pl using (g)
      union all
      select 'priority_changes',
             pc.id,
             pc.actor_id,
             'INCIDENT_PRIORITY_CHANGED',
             pc.incident_id,
             'sin prioridad → ' || pc.new_priority,
             pc.created_at
      from priority_changes pc) as e
order by 1;

commit;
