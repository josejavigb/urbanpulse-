#!/usr/bin/env bash
# Mide el tiempo en cada estado sin caché y con ella (spec lifecycle/025).
#
#   bash scripts/performance/audit-cache/run.sh [--quick] [--repetitions 3] [--seconds 120]
#
# Necesita Docker, Node, curl y git. Usa sus propios contenedores y red, sin Docker Compose.
# Mide el servicio tal como está en el último commit (HEAD), no el árbol de trabajo.
# --quick solo comprueba que el guion funciona: sus cifras no valen.
set -euo pipefail
# Git Bash convierte en rutas de Windows lo que parece una ruta, también las de dentro de los contenedores
export MSYS_NO_PATHCONV=1

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."

fail() { echo "run.sh: $*" >&2; exit 1; }

REPETITIONS=3 SECONDS_PER_RUN=120 WARMUP_SECONDS=30 LOADS="1 4 10" QUICK=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --quick) QUICK=1; shift ;;
    --repetitions) REPETITIONS="${2:?falta el valor de --repetitions}"; shift 2 ;;
    --seconds) SECONDS_PER_RUN="${2:?falta el valor de --seconds}"; shift 2 ;;
    *) fail "opción desconocida: $1" ;;
  esac
done
if [[ $QUICK -eq 1 ]]; then REPETITIONS=1 SECONDS_PER_RUN=8 WARMUP_SECONDS=5 LOADS="4"; fi
[[ "$REPETITIONS" =~ ^[1-9][0-9]*$ && "$SECONDS_PER_RUN" =~ ^[1-9][0-9]*$ ]] || fail "--repetitions y --seconds son números"

HERE=scripts/performance/audit-cache
MEASURE_024=docs/specs/lifecycle/024-consultas-de-auditoria
MIGRATIONS=services/audit/src/main/resources/db/migration
LABEL=urbanpulse.audit-cache
NETWORK=audit-cache-net
DB=audit-cache-db
SERVICE=audit-cache-service
K6=audit-cache-k6
IMAGE=audit-cache
DB_NAME=audit_cache

# --- Contenedores propios: solo se tocan los que llevan la etiqueta de este guion ---
exists() { docker container inspect "$1" >/dev/null 2>&1; }
owned() { [[ "$(docker container inspect -f "{{index .Config.Labels \"$LABEL\"}}" "$1" 2>/dev/null)" == true ]]; }
remove() { if exists "$1" && owned "$1"; then docker rm -f "$1" >/dev/null; fi; }

for name in "$DB" "$SERVICE" "$K6"; do
  if exists "$name" && ! owned "$name"; then fail "ya existe un contenedor $name que no es de este guion: no se toca"; fi
done

stop_containers() {
  for name in "$K6" "$SERVICE" "$DB"; do
    if exists "$name" && owned "$name"; then docker stop "$name" >/dev/null 2>&1 || true; fi
  done
}
trap stop_containers EXIT
trap 'exit 130' INT TERM

if docker network inspect "$NETWORK" >/dev/null 2>&1; then
  [[ "$(docker network inspect -f "{{index .Labels \"$LABEL\"}}" "$NETWORK")" == true ]] \
    || fail "ya existe una red $NETWORK que no es de este guion"
else
  docker network create --label "$LABEL=true" "$NETWORK" >/dev/null
fi

# --- Imagen del servicio, desde una copia del commit ---
COMMIT="$(git rev-parse --short HEAD)"
[[ -z "$(git status --porcelain -- services/audit)" ]] \
  || echo "Aviso: services/audit tiene cambios sin commit. Se mide el commit $COMMIT, sin ellos."
echo "Construyendo la imagen $IMAGE desde el commit $COMMIT..."
start=$SECONDS
git -c core.autocrlf=false archive --format=tar HEAD:services/audit | docker build -q -t "$IMAGE" - >/dev/null \
  || fail "no se pudo construir la imagen"
echo "   imagen lista en $((SECONDS - start)) s"

# --- Base de datos, con los datos de la spec 024 ---
psql_db() { docker exec -i "$DB" psql -q -v ON_ERROR_STOP=1 -U postgres -d "$DB_NAME" "$@"; }

start=$SECONDS
if exists "$DB"; then
  docker start "$DB" >/dev/null
  docker network connect "$NETWORK" "$DB" >/dev/null 2>&1 || true
else
  docker run -d --name "$DB" --label "$LABEL=true" --network "$NETWORK" --cpus 2 \
    -e POSTGRES_PASSWORD=bench postgres:16 -c shared_preload_libraries=pg_stat_statements >/dev/null
fi
# Por TCP: el servidor temporal de la primera inicialización solo escucha en el socket
for i in $(seq 1 120); do
  docker exec "$DB" pg_isready -q -h 127.0.0.1 -U postgres && break
  [[ $i -lt 120 ]] || fail "PostgreSQL no arranca (docker logs $DB)"
  sleep 0.5
done

# La marca se crea al final de la carga: si está, los datos están completos
if [[ "$(psql_db -At -c "select to_regclass('audit_cache_loaded') is not null" 2>/dev/null || true)" != t ]]; then
  echo "Cargando los datos de la spec 024 (solo la primera vez)..."
  docker exec "$DB" psql -q -v ON_ERROR_STOP=1 -U postgres -c "drop database if exists $DB_NAME" -c "create database $DB_NAME"
  for migration in V202612180900__audit_events V202612261200__audit_events_reject_truncate V202612261900__audit_summaries; do
    psql_db < "$MIGRATIONS/$migration.sql" >/dev/null
  done
  docker exec "$DB" rm -rf /tmp/medicion
  docker cp "$MEASURE_024" "$DB:/tmp/medicion" >/dev/null
  # medicion.sql carga los datos, crea los índices por incidencia y hace sus propias pruebas
  if ! output="$(docker exec "$DB" psql -q -U postgres -d "$DB_NAME" -f /tmp/medicion/medicion.sql 2>&1)"; then
    echo "$output" | tail -20 >&2
    fail "falló medicion.sql"
  fi
  psql_db < "$MIGRATIONS/V202612262130__audit_query_indexes.sql" >/dev/null
  psql_db -c "create extension pg_stat_statements" -c "create table audit_cache_loaded ()"
  psql_db -c "vacuum analyze"
fi
PERIODS="$(psql_db -At -c 'select count(*) from incident_state_periods')"
[[ "$PERIODS" -gt 0 ]] || fail "la base no tiene periodos"
echo "   base lista en $((SECONDS - start)) s, con $PERIODS periodos"

# --- Token de usar y tirar ---
while IFS= read -r line; do
  case "$line" in
    JWT_PUBLIC_KEY=*) export JWT_PUBLIC_KEY="${line#*=}" ;;
    TOKEN=*) export TOKEN="${line#*=}" ;;
  esac
done < <(node "$HERE/token.mjs")
[[ -n "${JWT_PUBLIC_KEY:-}" && -n "${TOKEN:-}" ]] || fail "no se pudo crear el token"

# --- Una ejecución ---
start_service() { # off | on
  remove "$SERVICE"
  local cache=()
  if [[ $1 == off ]]; then cache=(-e SPRING_CACHE_TYPE=none); fi
  docker run -d --name "$SERVICE" --label "$LABEL=true" --network "$NETWORK" --cpus 2 -p 127.0.0.1::8081 \
    -e AUDIT_DB_URL="jdbc:postgresql://$DB:5432/$DB_NAME" -e AUDIT_DB_USER=postgres -e AUDIT_DB_PASSWORD=bench \
    -e AUDIT_SERVICE_KEY=only-for-this-measurement -e JWT_PUBLIC_KEY -e SPRING_FLYWAY_ENABLED=false \
    ${cache[@]+"${cache[@]}"} "$IMAGE" >/dev/null
  MANAGEMENT="http://$(docker port "$SERVICE" 8081 | head -n 1)"
  for _ in $(seq 1 240); do
    curl -fs "$MANAGEMENT/actuator/health" >/dev/null 2>&1 && return 0
    [[ "$(docker container inspect -f '{{.State.Running}}' "$SERVICE")" == true ]] || break
    sleep 0.5
  done
  docker logs --tail 30 "$SERVICE" >&2
  fail "el servicio no responde"
}

load() { # modo, peticiones a la vez, segundos
  remove "$K6"
  MODE=$1 VUS=$2 DURATION="${3}s" BASE_URL="http://$SERVICE:8080" \
    docker create --name "$K6" --label "$LABEL=true" --network "$NETWORK" --cpus 2 \
    -e MODE -e VUS -e DURATION -e BASE_URL -e TOKEN grafana/k6:1.2.2 run --quiet /tmp/state-durations.js >/dev/null
  docker cp "$HERE/state-durations.js" "$K6:/tmp/state-durations.js" >/dev/null
  docker start -a "$K6" || fail "k6 ha fallado ($1, $2 a la vez): hay respuestas distintas de 200 o un error"
}

# Contadores de la caché: "aciertos fallos expulsiones", o "- - -" si la caché está apagada
cache_counters() {
  local metrics
  metrics="$(curl -fsS "$MANAGEMENT/actuator/prometheus")" || fail "no se pudieron leer las métricas"
  awk '
    /^cache_gets_total\{.*"state-durations"/ { if (/result="hit"/) { hit += $NF; found = 1 } if (/result="miss"/) miss += $NF }
    /^cache_evictions_total\{.*"state-durations"/ { evictions += $NF }
    END { if (found) printf "%.0f %.0f %.0f\n", hit, miss, evictions; else print "- - -" }
  ' <<< "$metrics"
}

OUT="scripts/performance/results/audit-cache/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT"
CSV="$OUT/ejecuciones.csv"
echo "repeticion,modo,a_la_vez,cache,peticiones,fallos,p50_ms,p95_ms,p99_ms,consultas,ms_base,aciertos_pct,expulsiones,consultas_por_1000" > "$CSV"

measure() { # repetición, modo, a la vez, off | on
  local rep=$1 mode=$2 vus=$3 cache=$4 began=$SECONDS
  echo "== repetición $rep · $mode · $vus a la vez · caché $cache"
  start_service "$cache"
  load warmup "$vus" "$WARMUP_SECONDS" >/dev/null
  psql_db -At -c "select pg_stat_statements_reset()" >/dev/null
  local hits0 misses0 evictions0 hits1 misses1 evictions1 before after
  before="$(cache_counters)"
  read -r hits0 misses0 evictions0 <<< "$before"
  if [[ $cache == on && $hits0 == - ]]; then fail "con caché no aparece cache_gets_total: ¿está la caché en el commit $COMMIT?"; fi
  if [[ $cache == off && $hits0 != - ]]; then fail "sin caché aparecen métricas de la caché: no está apagada"; fi

  load "$mode" "$vus" "$SECONDS_PER_RUN"
  docker cp "$K6:/tmp/summary.json" "$OUT/r$rep-$mode-$vus-$cache.json" >/dev/null

  local calls db_ms
  read -r calls db_ms <<< "$(psql_db -At -F ' ' -c "
    select coalesce(sum(calls), 0), round(coalesce(sum(total_exec_time), 0)::numeric, 1)
    from pg_stat_statements
    where query ilike '%percentile_cont%' and query ilike '%incident_state_periods%'
      and query not ilike '%pg_stat_statements%'")"
  after="$(cache_counters)"
  read -r hits1 misses1 evictions1 <<< "$after"

  node -e '
    const fs = require("fs");
    const [file, csv, rep, mode, vus, cache, calls, dbMs, h0, m0, e0, h1, m1, e1] = process.argv.slice(1);
    const s = JSON.parse(fs.readFileSync(file, "utf8"));
    let hitRate = "", evictions = "";
    if (cache === "on") {
      const hits = h1 - h0, total = hits + (m1 - m0);
      hitRate = total ? (100 * hits / total).toFixed(2) : "";
      evictions = e1 - e0;
    }
    fs.appendFileSync(csv, [rep, mode, vus, cache, s.requests, s.failures, s.p50.toFixed(1), s.p95.toFixed(1),
      s.p99.toFixed(1), calls, dbMs, hitRate, evictions, (1000 * calls / s.requests).toFixed(1)].join(",") + "\n");
  ' "$OUT/r$rep-$mode-$vus-$cache.json" "$CSV" "$rep" "$mode" "$vus" "$cache" "$calls" "$db_ms" \
    "$hits0" "$misses0" "$evictions0" "$hits1" "$misses1" "$evictions1"
  echo "   $calls consultas a la base · $((SECONDS - began)) s en total"
}

# Una detrás de otra, nunca a la vez: competirían por la CPU. Cada "antes" va seguido de su "después"
began=$SECONDS
for ((rep = 1; rep <= REPETITIONS; rep++)); do
  for mode in same distinct; do
    for vus in $LOADS; do
      measure "$rep" "$mode" "$vus" off
      measure "$rep" "$mode" "$vus" on
    done
  done
done

# --- Resumen: mediana y rango de las repeticiones de cada caso ---
node -e '
  const fs = require("fs");
  const [dir, commit, periods, seconds, warmup, quick] = process.argv.slice(1);
  const [header, ...lines] = fs.readFileSync(dir + "/ejecuciones.csv", "utf8").trim().split("\n");
  const names = header.split(",");
  const rows = lines.map(l => Object.fromEntries(l.split(",").map((v, i) => [names[i], v])));
  const median = v => v.length % 2 ? v[(v.length - 1) / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2;
  const cell = (group, column) => {
    const v = group.filter(r => r[column] !== "").map(r => Number(r[column])).sort((a, b) => a - b);
    if (!v.length) return "";
    const value = Math.round(median(v) * 10) / 10;
    return v.length === 1 ? String(value) : `${value} (${v[0]}–${v[v.length - 1]})`;
  };
  const columns = ["peticiones", "fallos", "p95_ms", "p99_ms", "consultas", "consultas_por_1000", "ms_base",
    "aciertos_pct", "expulsiones"];
  const out = ["# Tiempo en cada estado, sin caché y con ella", ""];
  if (quick === "1") out.push("**Ejecución corta (--quick): solo comprueba que el guion funciona. Sus cifras no valen.**", "");
  out.push(`Commit ${commit}, ${periods} periodos, ${seconds} s de medida y ${warmup} s de calentamiento por ejecución.`,
    "Cada cifra es la mediana (mínimo–máximo) de las repeticiones.", "");
  for (const [mode, title] of [["same", "El mismo periodo"], ["distinct", "Periodos distintos"]]) {
    out.push(`## ${title}`, "",
      "| A la vez | Caché | Peticiones | Fallos | p95 ms | p99 ms | Consultas | Consultas por 1.000 | ms de base | Aciertos % | Expulsiones |",
      "|---|---|---|---|---|---|---|---|---|---|---|");
    for (const vus of [...new Set(rows.map(r => r.a_la_vez))]) {
      for (const cache of ["off", "on"]) {
        const group = rows.filter(r => r.modo === mode && r.a_la_vez === vus && r.cache === cache);
        out.push(`| ${vus} | ${cache === "on" ? "sí" : "no"} | ${columns.map(c => cell(group, c)).join(" | ")} |`);
      }
    }
    out.push("");
  }
  fs.writeFileSync(dir + "/resumen.md", out.join("\n"));
' "$OUT" "$COMMIT" "$PERIODS" "$SECONDS_PER_RUN" "$WARMUP_SECONDS" "$QUICK"

echo
cat "$OUT/resumen.md"
echo "Ejecuciones: $((SECONDS - began)) s. Resultados en $OUT/"
