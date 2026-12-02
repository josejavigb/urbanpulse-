-- Principio de cada sesión de la carga (spec incidents/010, decisión 1). Se ejecuta el primero, en la misma sesión de
-- psql que los ficheros que lo siguen. Necesita las variables de psql seed, size, reference_date y distribution.
-- Todo cuelga de la fecha de referencia: ningún fichero usa la hora actual, salvo generated_at de dataset_info.

set client_min_messages = warning;
set timezone = 'UTC';

-- Semilla fija: random() da la misma secuencia en cada sesión con la misma semilla
select setseed(:seed / 2147483647.0) as seeded \gset

create temp table vd_params as
select :seed::bigint                                       as seed,
       :size::integer                                      as size,
       (:'reference_date')::date                           as reference_date,
       (:'reference_date')::date::timestamp at time zone 'UTC' as reference_at,
       (:'distribution')::jsonb                            as distribution;

-- Listas de pares [valor, proporción] del reparto, con su intervalo [lo, hi) en la recta de 0 a 1. El último llega
-- más allá de 1 para que ningún redondeo deje un valor fuera
create temp table vd_shares as
select list,
       e.value ->> 0 as key,
       e.value       as entry,
       e.ord,
       coalesce(sum((e.value ->> 1)::numeric) over w_before, 0) as lo,
       case
           when e.ord = jsonb_array_length(p.distribution -> list) then 2
           else sum((e.value ->> 1)::numeric) over w_upto
           end       as hi
from vd_params p
         cross join unnest(array ['finalStatus', 'categories', 'districts', 'locationSource', 'priority',
                                  'duplicateStatus']) as list
         cross join lateral jsonb_array_elements(p.distribution -> list) with ordinality as e(value, ord)
window w_before as (partition by list order by e.ord rows between unbounded preceding and 1 preceding),
       w_upto as (partition by list order by e.ord rows between unbounded preceding and current row);
