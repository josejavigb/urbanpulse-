#!/usr/bin/env bash
# Mide los indicadores del panel sin caché y con ella (spec search/015).
#
#   bash scripts/performance/panel-cache/run.sh [--quick] [--distinct]
#
# Necesita Docker, Node, curl y git. Usa sus propios contenedores, red y volumen, sin Docker Compose.
# Mide la aplicación tal como está en el último commit (HEAD), no el árbol de trabajo.
# --quick solo comprueba que el guion funciona, con 1.000 incidencias: sus cifras no valen.
# --distinct mide solo el operador con filtros distintos, el caso en el que la caché no ayuda.
set -euo pipefail
# Git Bash convierte en rutas de Windows lo que parece una ruta, también las de dentro de los contenedores
export MSYS_NO_PATHCONV=1

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."

fail() { echo "run.sh: $*" >&2; exit 1; }

# SAME: segundos con los mismos filtros, para que un resultado de 30 s caduque dos veces.
# SHORT y LONG: segundos de los demás casos; con 10 a la vez salen pocas peticiones, así que se mide más rato
SIZE=100000 REPETITIONS=3 LOADS="1 4 10" WARMUP=30 SAME=70 SHORT=20 LONG=60 NOTE="" ONLY_DISTINCT=false
for option in "$@"; do
  case "$option" in
    --quick) SIZE=1000 REPETITIONS=1 LOADS="4" WARMUP=3 SAME=4 SHORT=4 LONG=4
      NOTE="**Pasada corta (--quick): solo comprueba que el guion funciona. Sus cifras no valen.** " ;;
    --distinct) ONLY_DISTINCT=true ;;
    *) fail "opción desconocida: $option" ;;
  esac
done

HERE=scripts/performance/panel-cache
LABEL=urbanpulse.panel-cache-bench
NETWORK=panel-cache-bench-net
VOLUME=panel-cache-bench-pgdata
DB=panel-cache-bench-db
APP=panel-cache-bench-app
K6=panel-cache-bench-k6
IMAGE=panel-cache-bench
DB_NAME="panel_cache_$SIZE"

# --- Contenedores propios: solo se tocan los que llevan la etiqueta de este guion ---
exists() { docker container inspect "$1" >/dev/null 2>&1; }
owned() { [[ "$(docker container inspect -f "{{index .Config.Labels \"$LABEL\"}}" "$1" 2>/dev/null)" == true ]]; }
remove() { if exists "$1" && owned "$1"; then docker rm -f "$1" >/dev/null; fi; }

for name in "$DB" "$APP" "$K6"; do
  if exists "$name" && ! owned "$name"; then fail "ya existe un contenedor $name que no es de este guion: no se toca"; fi
done

stop_containers() {
  for name in "$K6" "$APP" "$DB"; do
    if exists "$name" && owned "$name"; then docker stop "$name" >/dev/null 2>&1 || true; fi
  done
}
trap stop_containers EXIT
trap 'exit 130' INT TERM

for kind in network volume; do
  name=$NETWORK; [[ $kind == network ]] || name=$VOLUME
  if docker "$kind" inspect "$name" >/dev/null 2>&1; then
    [[ "$(docker "$kind" inspect -f "{{index .Labels \"$LABEL\"}}" "$name")" == true ]] \
      || fail "$name ya existe ($kind) y no es de este guion"
  else
    docker "$kind" create --label "$LABEL=true" "$name" >/dev/null
  fi
done

# --- Imagen de la aplicación, desde una copia del commit ---
COMMIT="$(git rev-parse --short HEAD)"
[[ -z "$(git status --porcelain -- src pom.xml)" ]] || echo "Aviso: hay cambios sin commit. Se mide el commit $COMMIT, sin ellos."
echo "Construyendo la imagen $IMAGE desde el commit $COMMIT..."
git -c core.autocrlf=false archive --format=tar HEAD | docker build -q -t "$IMAGE" - >/dev/null || fail "no se pudo construir la imagen"

# --- Base de datos ---
psql_db() { docker exec -i "$DB" psql -X -q -v ON_ERROR_STOP=1 -U postgres -d "${ON:-$DB_NAME}" "$@"; }
value() { psql_db -At -c "$1"; }

if exists "$DB"; then
  docker start "$DB" >/dev/null
else
  docker run -d --name "$DB" --label "$LABEL=true" --network "$NETWORK" --cpus 2 -v "$VOLUME:/var/lib/postgresql/data" \
    -e POSTGRES_PASSWORD=bench postgres:16 -c shared_preload_libraries=pg_stat_statements >/dev/null
fi
# Por TCP: el servidor temporal de la primera inicialización solo escucha en el socket
for i in $(seq 1 120); do
  docker exec "$DB" pg_isready -q -h 127.0.0.1 -U postgres && break
  [[ $i -lt 120 ]] || fail "PostgreSQL no arranca (docker logs $DB)"
  sleep 0.5
done

# --- La aplicación ---
start_app() { # off | on
  remove "$APP"
  local cache=()
  if [[ $1 == off ]]; then cache=(-e SPRING_CACHE_TYPE=none); fi
  docker run -d --name "$APP" --label "$LABEL=true" --network "$NETWORK" --cpus 2 -p 127.0.0.1::8081 \
    -e DB_URL="jdbc:postgresql://$DB:5432/$DB_NAME" -e DB_USER=postgres -e DB_PASSWORD=bench \
    -e JWT_PRIVATE_KEY -e JWT_PUBLIC_KEY -e SPRING_PROFILES_ACTIVE=dev,perf -e URBANPULSE_AUTO_CLOSE_CRON=- \
    ${cache[@]+"${cache[@]}"} "$IMAGE" >/dev/null
  MANAGEMENT="http://$(docker port "$APP" 8081 | head -n 1)"
  for _ in $(seq 1 240); do
    curl -fs "$MANAGEMENT/actuator/health" >/dev/null 2>&1 && return 0
    [[ "$(docker container inspect -f '{{.State.Running}}' "$APP")" == true ]] || break
    sleep 0.5
  done
  docker logs --tail 30 "$APP" >&2
  fail "la aplicación no responde"
}

read_tokens() { # id del operador, id del técnico
  while IFS='=' read -r name text; do export "$name=$text"; done < <(node "$HERE/token.mjs" "$1" "$2")
  [[ -n "${TECHNICIAN_TOKEN:-}" ]] || fail "no se pudieron crear los tokens"
}

# La marca se crea al final de la carga: si está, los datos están completos
if [[ "$(value "select to_regclass('panel_cache_loaded') is not null" 2>/dev/null || true)" != t ]]; then
  echo "Cargando $SIZE incidencias (solo la primera vez)..."
  ON=postgres psql_db -c "drop database if exists $DB_NAME with (force)" -c "create database $DB_NAME" \
    -c "alter database $DB_NAME set synchronous_commit = off"
  read_tokens 1 1
  start_app off # crea las tablas
  docker stop "$APP" >/dev/null
  node "$HERE/load.mjs" "$SIZE" | psql_db >/dev/null
  # La tabla del panel la llena el relleno de la aplicación, que se lanza al arrancar si no consta terminado
  psql_db -c "truncate incident_facts, incident_fact_districts" -c "delete from search_backfill_markers" -c "analyze"
  start_app off
  for i in $(seq 1 600); do
    [[ "$(value 'select count(*) from search_backfill_markers')" == 1 ]] && break
    [[ $i -lt 600 ]] || fail "el relleno de la tabla del panel no termina (docker logs $APP)"
    sleep 2
  done
  docker stop "$APP" >/dev/null
  # Esta base no tiene el catálogo municipal: los distritos salen de la carga
  psql_db -c "insert into incident_fact_districts select incident_id, district from volume_incident_districts" \
    -c "create extension pg_stat_statements" -c "vacuum analyze" -c "create table panel_cache_loaded ()" \
    -c "alter database $DB_NAME reset synchronous_commit"
fi
[[ "$(value 'select count(*) from incident_facts')" == "$SIZE" ]] || fail "la tabla del panel no tiene $SIZE incidencias"

# El técnico: el del departamento con más incidencias asignadas, si solo pertenece a ese
OPERATOR="$(value "select min(id) from users where role = 'OPERATOR'")"
TECHNICIAN="$(value "
  select min(ud.user_id) from user_departments ud
  where ud.department_id = (select department_id from assignments where ended_at is null
                            group by department_id order by count(*) desc limit 1)
    and (select count(*) from user_departments other where other.user_id = ud.user_id) = 1")"
[[ -n "$OPERATOR" && -n "$TECHNICIAN" ]] || fail "la base no tiene un operador y un técnico que sirvan"
read_tokens "$OPERATOR" "$TECHNICIAN"

# --- Una ejecución ---
load() { # token, modo, peticiones a la vez, segundos
  remove "$K6"
  TOKEN=$1 MODE=$2 VUS=$3 DURATION="${4}s" BASE_URL="http://$APP:8080" \
    docker create --name "$K6" --label "$LABEL=true" --network "$NETWORK" --cpus 2 \
    -e TOKEN -e MODE -e VUS -e DURATION -e BASE_URL grafana/k6:1.2.2 run --quiet /tmp/indicators.js >/dev/null
  docker cp "$HERE/indicators.js" "$K6:/tmp/indicators.js" >/dev/null
  docker start -a "$K6" || fail "k6 no ha podido medir ($2, $3 a la vez)"
}

# Si el calentamiento ya falla, el problema es de la preparación: no tiene sentido medir
warm_up() { # token
  local result
  result="$(load "$1" warmup 4 "$WARMUP")"
  [[ "$result" == *" 0 fallos"* ]] || fail "el calentamiento tiene respuestas sin datos o distintas de 200: $result"
}

# Contadores de la caché: "aciertos fallos expulsiones", o "- - -" si está apagada
cache_counters() {
  local metrics
  metrics="$(curl -fsS "$MANAGEMENT/actuator/prometheus")" || fail "no se pudieron leer las métricas"
  awk '
    /^cache_gets_total\{.*"indicators"/ { if (/result="hit"/) { hit += $NF; found = 1 } if (/result="miss"/) miss += $NF }
    /^cache_evictions_total\{.*"indicators"/ { evictions += $NF }
    END { if (found) printf "%.0f %.0f %.0f\n", hit, miss, evictions; else print "- - -" }
  ' <<< "$metrics"
}

OUT="scripts/performance/results/panel-cache/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT"
CSV="$OUT/ejecuciones.csv"
echo "repeticion,caso,a_la_vez,cache,peticiones,fallos,p50_ms,p95_ms,p99_ms,calculos,consultas,ms_base,aciertos_pct,expulsiones" > "$CSV"

measure() { # repetición, operator | technician, modo, a la vez, off | on
  local rep=$1 who=$2 mode=$3 vus=$4 cache=$5 token=$OPERATOR_TOKEN seconds=$SHORT
  if [[ $who == technician ]]; then token=$TECHNICIAN_TOKEN; fi
  if [[ $vus == 10 ]]; then seconds=$LONG; fi
  if [[ $who == operator && $mode != distinct ]]; then seconds=$SAME; fi
  echo "== repetición $rep · $who $mode · $vus a la vez · caché $cache"
  value "select pg_stat_statements_reset()" >/dev/null
  local hits0 misses0 evictions0 hits1 misses1 evictions1 calculations calls db_ms
  read -r hits0 misses0 evictions0 <<< "$(cache_counters)"
  if [[ $cache == on && $hits0 == - ]]; then fail "con caché no aparece cache_gets_total: ¿está la caché en el commit $COMMIT?"; fi
  if [[ $cache == off && $hits0 != - ]]; then fail "sin caché aparecen sus métricas: no está apagada"; fi

  load "$token" "$mode" "$vus" "$seconds"
  docker cp "$K6:/tmp/summary.json" "$OUT/r$rep-$who-$mode-$vus-$cache.json" >/dev/null
  read -r hits1 misses1 evictions1 <<< "$(cache_counters)"
  # Un cálculo hace una vez la consulta de los totales, la única que suma report_count
  read -r calculations calls db_ms <<< "$(psql_db -At -F ' ' -c "
    select coalesce(sum(calls) filter (where query like '%sum(f.report_count)%'), 0), coalesce(sum(calls), 0),
           round(coalesce(sum(total_exec_time), 0)::numeric, 1)
    from pg_stat_statements
    where query like '%incident_facts%' and query not like '%pg_stat_statements%'")"

  local rate="" evictions=""
  if [[ $cache == on ]]; then
    if [[ $mode == distinct && $hits1 != "$hits0" ]]; then fail "con filtros distintos no puede haber aciertos: hay $((hits1 - hits0))"; fi
    evictions=$((evictions1 - evictions0))
    rate="$(awk -v h=$((hits1 - hits0)) -v m=$((misses1 - misses0)) 'BEGIN { if (h + m) printf "%.2f", 100 * h / (h + m) }')"
  fi
  node -e '
    const [file, ...rest] = process.argv.slice(1);
    const s = JSON.parse(require("fs").readFileSync(file, "utf8"));
    const ms = [s.p50, s.p95, s.p99].map(v => v.toFixed(1));
    console.log([...rest.slice(0, 4), s.requests, s.failures, ...ms, ...rest.slice(4)].join(","));
  ' "$OUT/r$rep-$who-$mode-$vus-$cache.json" "$rep" "$who-$mode" "$vus" "$cache" "$calculations" "$calls" "$db_ms" \
    "$rate" "$evictions" >> "$CSV"
}

# Una detrás de otra, nunca a la vez: competirían por la CPU. Cada repetición empieza por un lado distinto, para que el
# orden no favorezca a ninguno. Entre dos casos con los mismos filtros pasan otros, así que el resultado ya ha caducado.
began=$SECONDS
for ((rep = 1; rep <= REPETITIONS; rep++)); do
  order="off on"; if ((rep % 2 == 0)); then order="on off"; fi
  for cache in $order; do
    start_app "$cache"
    echo "Calentando..."
    warm_up "$OPERATOR_TOKEN"
    if [[ $ONLY_DISTINCT == true ]]; then
      for vus in $LOADS; do
        measure "$rep" operator distinct "$vus" "$cache"
        sleep 31 # la siguiente empieza por los mismos periodos: que hayan caducado
      done
      continue
    fi
    warm_up "$TECHNICIAN_TOKEN"
    for vus in $LOADS; do
      measure "$rep" operator month "$vus" "$cache"
      measure "$rep" operator year "$vus" "$cache"
      measure "$rep" operator distinct "$vus" "$cache"
      measure "$rep" technician month "$vus" "$cache"
      measure "$rep" technician year "$vus" "$cache"
    done
  done
done

echo
SECONDS_NOTE="Mismos filtros: $SAME s por ejecución. Los demás casos: $SHORT s, y $LONG s con 10 a la vez."
if [[ $ONLY_DISTINCT == true ]]; then SECONDS_NOTE="Solo filtros distintos: $SHORT s por ejecución, y $LONG s con 10 a la vez."; fi
node "$HERE/summary.mjs" "$OUT" "${NOTE}Commit $COMMIT, $SIZE incidencias. $SECONDS_NOTE"
echo "Ejecuciones: $((SECONDS - began)) s. Resultados en $OUT/"
if awk -F, 'NR > 1 && $6 > 0 { found = 1 } END { exit !found }' "$CSV"; then
  fail "hay peticiones fallidas: mira la columna de fallos antes de usar las cifras"
fi
