-- Avisos de las incidencias generadas (spec incidents/010, "Datos"): uno por cambio de estado para quien la reportó,
-- salvo si el cambio lo hizo él mismo (la reapertura), como NotificationListener. El texto y la clave son los de
-- NotificationMessages y EventKeys. Sin leer, el 20 %, sobre todo los recientes.

begin;

insert into notifications (id, recipient_id, incident_id, message, read, event_key, created_at, email_status)
select row_number() over (order by c.id),
       pl.reporter_id,
       c.g,
       'Tu incidencia «' || pl.title || '» está ' || case c.to_status
                                                         when 'VALIDATED' then 'validada'
                                                         when 'REJECTED' then 'rechazada'
                                                         when 'ASSIGNED' then 'asignada'
                                                         when 'IN_PROGRESS' then 'en curso'
                                                         when 'RESOLVED' then 'resuelta'
                                                         when 'REOPENED' then 'reabierta'
                                                         when 'CLOSED' then 'cerrada'
           end || '.',
       -- Leído salvo los unreadShare con más peso: sobre todo reciente, con algo de azar
       row_number() over (order by p.unread_recency_weight
                                       * extract(epoch from c.at - (p.reference_at - interval '365 days'))
                                       / (365 * 86400)
                                       + (1 - p.unread_recency_weight) * pl.noise[c.step] desc, c.id)
           > p.unread_total,
       -- La clave de EventKeys, con el instante en el formato de Instant.toString
       'IncidentStatusChanged:' || c.g || ':' || c.to_status || ':'
           || to_char(c.at, 'YYYY-MM-DD"T"HH24:MI:SS')
           || case
                  when us.micros = 0 then ''
                  when us.micros % 1000 = 0 then '.' || lpad((us.micros / 1000)::text, 3, '0')
                  else '.' || lpad(us.micros::text, 6, '0')
           end || 'Z',
       c.at,
       null
from vd_changes c
         join vd_plan pl using (g)
         cross join lateral (select (extract(microseconds from c.at)::bigint % 1000000) as micros) as us
         cross join (select reference_at,
                            (distribution ->> 'unreadRecencyWeight')::double precision as unread_recency_weight,
                            round((distribution ->> 'unreadShare')::numeric
                                      * (select count(*)
                                         from vd_changes c2
                                                  join vd_plan pl2 using (g)
                                         where c2.actor_id is distinct from pl2.reporter_id)) as unread_total
                     from vd_params) as p
where c.actor_id is distinct from pl.reporter_id
order by c.id;

commit;
