-- Candidatos a duplicado (spec incidents/010, "Datos"): el 3 % de las incidencias, cada una contra otra anterior, en
-- PENDING, CONFIRMED o REJECTED según duplicateStatus. El detector los crea justo después del alta.

begin;

insert into duplicate_candidates (id, original_incident_id, duplicate_incident_id, similarity_score, status,
                                  created_at, decision_reason)
with chosen as (
    select pl.g,
           pl.u,
           pl.created_at,
           row_number() over (order by pl.u[21], pl.g) as duplicate_rank
    from vd_plan pl
    where pl.g > 1),
     decided as (
         select c.*,
                (row_number() over (order by c.u[23], c.g) - 0.5) / count(*) over () as f
         from chosen c
                  cross join vd_params p
         where c.duplicate_rank <= round((p.distribution ->> 'duplicateShare')::numeric * p.size))
select md5('duplicate_candidates:' || d.g)::uuid,
       -- Una de las 30 anteriores
       d.g - 1 - floor(d.u[22] * least(30, d.g - 1))::integer,
       d.g,
       round((0.6 + 0.4 * d.u[24])::numeric, 3)::double precision,
       s.key,
       d.created_at + least(interval '2 seconds', (p.reference_at - d.created_at) / 2),
       case s.key
           when 'CONFIRMED' then 'Es la misma incidencia'
           when 'REJECTED' then 'Son incidencias distintas'
           end
from decided d
         cross join vd_params p
         join vd_shares s on s.list = 'duplicateStatus' and d.f >= s.lo and d.f < s.hi
order by d.g;

commit;
