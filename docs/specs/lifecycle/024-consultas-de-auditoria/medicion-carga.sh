#!/bin/bash
# Compara calcular los indicadores sobre el registro y leerlos de las tablas resumen (spec lifecycle/024, decisión 1),
# con 1, 4 y 10 consultas a la vez. Se ejecuta dentro del contenedor, después de medicion-lecturas.sql.
# Cada consulta es uno de los cuatro indicadores, al azar, con un año de periodo.
set -euo pipefail
db=audit_indices
seconds=${1:-10}
work=$(mktemp -d)
cd "$work"
mkdir registro resumen

days="cast(occurred_at at time zone 'Europe/Madrid' as date)"
in_year="occurred_at >= '2026-01-01 00:00+01' and occurred_at < '2027-01-01 00:00+01'"
durations="select status, percentile_cont(0.5) within group (order by seconds) / 3600,
  percentile_cont(0.9) within group (order by seconds) / 3600, count(*)
  from (select status, cast(extract(epoch from left_at - entered_at) as double precision) as seconds from"
last="cross join lateral (select e.actor_role, e.actor_name from audit_events e where e.actor_id = s.actor_id
  order by e.occurred_at desc, e.event_id desc limit 1) last order by s.actor_id;"

cat > registro/actividad.sql <<SQL
select $days, type, count(*) from audit_events where $in_year group by 1, 2 order by 1, 2;
SQL
cat > registro/reabiertas.sql <<SQL
select $days, count(*) filter (where type = 'INCIDENT_REOPENED'), count(*) filter (where type = 'INCIDENT_REJECTED')
from audit_events where $in_year and type in ('INCIDENT_REOPENED', 'INCIDENT_REJECTED') group by 1 order by 1;
SQL
cat > registro/personas.sql <<SQL
select s.actor_id, last.actor_role, last.actor_name, s.total from (select actor_id, count(*) as total
  from audit_events where $in_year and actor_role in ('OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR')
  group by actor_id order by actor_id limit 21) s $last
SQL
cat > registro/duraciones.sql <<SQL
$durations (select status, occurred_at as entered_at, next_at as left_at
    from (select occurred_at, coalesce(to_status, 'REPORTED') as status, lead(occurred_at) over w as next_at,
                 lead(from_status) over w as next_from
          from audit_events
          where incident_uuid is not null and (type = 'INCIDENT_CREATED' or from_status <> to_status)
          window w as (partition by incident_uuid order by occurred_at, event_id)) changes
    where next_from = status) p
  where left_at >= '2026-01-01 00:00+01' and left_at < '2027-01-01 00:00+01') periods group by status order by status;
SQL

in_days="day >= '2026-01-01' and day <= '2026-12-31'"
cat > resumen/actividad.sql <<SQL
select day, type, sum(action_count) from activity_by_day where $in_days group by 1, 2 order by 1, 2;
SQL
cat > resumen/reabiertas.sql <<SQL
select day, coalesce(sum(action_count) filter (where type = 'INCIDENT_REOPENED'), 0),
  coalesce(sum(action_count) filter (where type = 'INCIDENT_REJECTED'), 0)
from activity_by_day where $in_days and type in ('INCIDENT_REOPENED', 'INCIDENT_REJECTED') group by 1 order by 1;
SQL
cat > resumen/personas.sql <<SQL
select s.actor_id, last.actor_role, last.actor_name, s.total from (select actor_id, sum(action_count) as total
  from staff_activity_by_day where $in_days group by actor_id order by actor_id limit 21) s $last
SQL
cat > resumen/duraciones.sql <<SQL
$durations incident_state_periods
  where left_at >= '2026-01-01 00:00+01' and left_at < '2027-01-01 00:00+01') periods group by status order by status;
SQL

names=(actividad reabiertas personas duraciones)
echo "origen,a_la_vez,indicador,consultas,mediana_ms,p95_ms"
for source in registro resumen; do
  for clients in 1 4 10; do
    files=()
    for name in "${names[@]}"; do files+=(-f "$source/$name.sql"); done
    rm -f load.*
    pgbench -n -U postgres -d "$db" -c "$clients" -j 1 -T "$seconds" --random-seed=24 \
      -l --log-prefix=load "${files[@]}" > /dev/null 2>&1
    # Columnas del registro de pgbench: 3, duración en microsegundos; 4, número de fichero
    for index in all 0 1 2 3; do
      label=todos
      [ "$index" = all ] || label=${names[$index]}
      cat load.* | awk -v i="$index" 'i == "all" || $4 == i { print $3 / 1000 }' | sort -n \
        | awk -v l="$source,$clients,$label" '{ v[NR] = $1 }
            END { printf "%s,%d,%.0f,%.0f\n", l, NR, v[int((NR + 1) / 2)], v[int(NR * 0.95 + 0.9999)] }'
    done
  done
done
rm -rf "$work"
