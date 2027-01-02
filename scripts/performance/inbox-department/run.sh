#!/usr/bin/env bash
# Mide la bandeja por departamento antes y después de filtrar por lotes (spec search/019).
#
#   bash scripts/performance/inbox-department/run.sh [--quick | --clean]
#
# Necesita Docker, Node, curl y git. Usa sus propios contenedores, red y volumen, sin Docker Compose.
# "Después" es el último commit (HEAD), no el árbol de trabajo. "Antes" es el commit de develop del que sale la rama;
# se puede elegir otro con BEFORE=<commit>.
# --quick solo comprueba que el guion funciona, con 1.000 incidencias: sus cifras no valen.
# SIZES=1000000 mide solo ese tamaño, por ejemplo para seguir tras un corte.
# PostgreSQL usa como mucho 2,5 GB (DB_MEMORY): sin límite, su caché de disco puede dejar sin memoria un equipo de 16 GB.
# --clean borra los contenedores, la red, el volumen y las imágenes de este guion, y nada más.
# Los datos se conservan en el volumen para no cargarlos otra vez: con 1.000.000 tardan unos 20 minutos.
set -euo pipefail
# Git Bash convierte en rutas de Windows lo que parece una ruta, también las de dentro de los contenedores
export MSYS_NO_PATHCONV=1

cd "$(dirname "${BASH_SOURCE[0]}")/../../.."

fail() { echo "run.sh: $*" >&2; exit 1; }

SIZES="${SIZES:-100000 1000000}" REPETITIONS=3 START=30 WARMUP=10 MEASURE=60 NOTE="" CLEAN=false
case "${1:-}" in
  "") ;;
  --quick) SIZES=1000 REPETITIONS=1 START=3 WARMUP=2 MEASURE=5
    NOTE="**Pasada corta (--quick): solo comprueba que el guion funciona. Sus cifras no valen.** " ;;
  --clean) CLEAN=true ;;
  *) fail "opción desconocida: $1" ;;
esac

HERE=scripts/performance/inbox-department
LABEL=urbanpulse.inbox-department-bench
NAME=inbox-department-bench
NETWORK=$NAME-net VOLUME=$NAME-pgdata DB=$NAME-db APP=$NAME-app K6=$NAME-k6 IMAGE=$NAME
DB_MEMORY="${DB_MEMORY:-2500m}"

# --- Solo se toca lo que lleva la etiqueta de este guion ---
exists() { docker "$1" inspect "$2" >/dev/null 2>&1; }
owned() { # container | network | volume, nombre
  local labels=.Labels
  if [[ $1 == container ]]; then labels=.Config.Labels; fi
  [[ "$(docker "$1" inspect -f "{{index $labels \"$LABEL\"}}" "$2" 2>/dev/null)" == true ]]
}
remove() { if exists container "$1"; then docker rm -f "$1" >/dev/null; fi; }

for item in "container $DB" "container $APP" "container $K6" "network $NETWORK" "volume $VOLUME"; do
  read -r kind name <<< "$item"
  if exists "$kind" "$name" && ! owned "$kind" "$name"; then fail "$name ya existe ($kind) y no es de este guion: no se toca"; fi
done

if [[ $CLEAN == true ]]; then
  for name in "$K6" "$APP" "$DB"; do remove "$name"; done
  if exists network "$NETWORK"; then docker network rm "$NETWORK" >/dev/null; fi
  if exists volume "$VOLUME"; then docker volume rm "$VOLUME" >/dev/null; fi
  for version in before after; do
    if exists image "$IMAGE:$version"; then docker image rm "$IMAGE:$version" >/dev/null; fi
  done
  echo "Borrado todo lo de este guion."
  exit 0
fi

stop_containers() {
  for name in "$K6" "$APP" "$DB"; do
    if exists container "$name"; then docker stop "$name" >/dev/null 2>&1 || true; fi
  done
}
trap stop_containers EXIT
trap 'exit 130' INT TERM

exists network "$NETWORK" || docker network create --label "$LABEL=true" "$NETWORK" >/dev/null
exists volume "$VOLUME" || docker volume create --label "$LABEL=true" "$VOLUME" >/dev/null

# --- Una imagen por versión, desde una copia de cada commit ---
AFTER="$(git rev-parse --short HEAD)"
BEFORE="$(git rev-parse --short "${BEFORE:-$(git merge-base HEAD origin/develop)}^{commit}")"
if git diff --quiet "$BEFORE" "$AFTER" -- src; then fail "antes ($BEFORE) y después ($AFTER) tienen el mismo código"; fi
[[ -z "$(git status --porcelain -- src pom.xml)" ]] || echo "Aviso: hay cambios sin commit. Se mide el commit $AFTER, sin ellos."
build() { git -c core.autocrlf=false archive --format=tar "$2" | docker build -q -t "$IMAGE:$1" - >/dev/null; }
echo "Construyendo las imágenes: antes ($BEFORE) y después ($AFTER)..."
build before "$BEFORE" & first=$!
build after "$AFTER" & second=$!
wait "$first" || fail "no se pudo construir la imagen de antes"
wait "$second" || fail "no se pudo construir la imagen de después"

# --- Base de datos ---
psql_db() { docker exec -i "$DB" psql -X -q -v ON_ERROR_STOP=1 -U postgres -d "${ON:-$DB_NAME}" "$@"; }
value() { psql_db -At -c "$1"; }

if exists container "$DB"; then
  docker update --memory "$DB_MEMORY" --memory-swap "$DB_MEMORY" "$DB" >/dev/null
  docker start "$DB" >/dev/null
else
  docker run -d --name "$DB" --label "$LABEL=true" --network "$NETWORK" --cpus 2 --memory "$DB_MEMORY" --memory-swap "$DB_MEMORY" --shm-size 256m \
    -v "$VOLUME:/var/lib/postgresql/data" -e POSTGRES_PASSWORD=bench postgres:16 >/dev/null
fi
# Por TCP: el servidor temporal de la primera inicialización solo escucha en el socket
for i in $(seq 1 120); do
  docker exec "$DB" pg_isready -q -h 127.0.0.1 -U postgres && break
  [[ $i -lt 120 ]] || fail "PostgreSQL no arranca (docker logs $DB)"
  sleep 0.5
done

# --- La aplicación ---
start_app() { # before | after
  remove "$APP"
  docker run -d --name "$APP" --label "$LABEL=true" --network "$NETWORK" --cpus 2 -p 127.0.0.1::8080 -p 127.0.0.1::8081 \
    -e DB_URL="jdbc:postgresql://$DB:5432/$DB_NAME" -e DB_USER=postgres -e DB_PASSWORD=bench \
    -e JWT_PRIVATE_KEY -e JWT_PUBLIC_KEY -e SPRING_PROFILES_ACTIVE=dev,perf -e URBANPULSE_AUTO_CLOSE_CRON=- \
    "$IMAGE:$1" >/dev/null
  local management
  management="http://$(docker port "$APP" 8081 | head -n 1)"
  for _ in $(seq 1 240); do
    curl -fs "$management/actuator/health" >/dev/null 2>&1 && return 0
    [[ "$(docker container inspect -f '{{.State.Running}}' "$APP")" == true ]] || break
    sleep 0.5
  done
  docker logs --tail 30 "$APP" >&2
  fail "la aplicación no responde"
}

read_tokens() { # id del operador, del técnico y del administrador
  while IFS='=' read -r name text; do export "$name=$text"; done < <(node scripts/performance/panel-cache/token.mjs "$@")
  [[ -n "${ADMIN_TOKEN:-}" ]] || fail "no se pudieron crear los tokens"
}

load_data() {
  # La marca se crea al final de la carga: si está, los datos están completos
  if [[ "$(ON=postgres value "select count(*) from pg_database where datname = '$DB_NAME'")" == 1 ]] \
    && [[ "$(value "select to_regclass('inbox_department_loaded') is not null")" == t ]]; then return 0; fi
  echo "Cargando $SIZE incidencias (solo la primera vez)..."
  ON=postgres psql_db -c "drop database if exists $DB_NAME with (force)" -c "create database $DB_NAME" \
    -c "alter database $DB_NAME set synchronous_commit = off"
  read_tokens 1 1 1
  start_app before # crea las tablas
  # El relleno de la tabla del panel termina aquí, con la base vacía, y ya no se lanza durante la medición. La bandeja
  # no lee esa tabla
  for i in $(seq 1 60); do
    [[ "$(value 'select count(*) from search_backfill_markers')" == 1 ]] && break
    [[ $i -lt 60 ]] || fail "el relleno de la tabla del panel no termina (docker logs $APP)"
    sleep 0.5
  done
  docker stop "$APP" >/dev/null
  node scripts/performance/panel-cache/load.mjs "$SIZE" | psql_db >/dev/null
  psql_db -c "vacuum analyze" -c "create table inbox_department_loaded ()" \
    -c "alter database $DB_NAME reset synchronous_commit"
}

# --- Una ejecución ---
load() { # token, filtros, segundos, segundos entre peticiones de cada usuario (1)
  remove "$K6"
  TOKEN=$1 QUERY=$2 DURATION="${3}s" PACING="${4:-1}" BASE_URL="http://$APP:8080" \
    docker create --name "$K6" --label "$LABEL=true" --network "$NETWORK" --cpus 2 \
    -e TOKEN -e QUERY -e DURATION -e PACING -e BASE_URL grafana/k6:1.2.2 run --quiet /tmp/inbox.js >/dev/null
  docker cp "$HERE/inbox.js" "$K6:/tmp/inbox.js" >/dev/null 2>&1
  docker start -a "$K6" || fail "k6 no ha podido medir ($2)"
}

OUT="scripts/performance/results/inbox-department/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT"
CSV="$OUT/ejecuciones.csv"
echo "tamano,repeticion,caso,version,peticiones,fallos,incidencias,p50_ms,p95_ms,p99_ms" > "$CSV"

measure() { # repetición, before | after, caso, token, filtros
  echo "== $SIZE · repetición $1 · $2 · $3"
  load "$4" "$5" "$WARMUP" >/dev/null
  load "$4" "$5" "$MEASURE"
  local file="$OUT/$SIZE/r$1-$3-$2.json"
  docker cp "$K6:/tmp/summary.json" "$file" >/dev/null 2>&1
  node -e '
    const [file, ...rest] = process.argv.slice(1);
    const s = JSON.parse(require("fs").readFileSync(file, "utf8"));
    if (s.failures > 0) { console.error(`hay ${s.failures} peticiones fallidas: ${file}`); process.exit(1); }
    console.log([...rest, s.requests, s.failures, ...[s.items, s.p50, s.p95, s.p99].map(v => v.toFixed(1))].join(","));
  ' "$file" "$SIZE" "$1" "$3" "$2" >> "$CSV" || fail "la medición no vale"
}

began=$SECONDS
for SIZE in $SIZES; do
  DB_NAME="inbox_department_$SIZE"
  mkdir -p "$OUT/$SIZE"
  load_data
  [[ "$(value 'select count(*) from incidents')" == "$SIZE" ]] || fail "la base no tiene $SIZE incidencias"

  # El departamento con más incidencias asignadas, y un técnico que solo pertenece a ese
  DEPARTMENT="$(value "select department_id from assignments where ended_at is null
    group by department_id order by count(*) desc, department_id limit 1")"
  TECHNICIAN="$(value "select min(ud.user_id) from user_departments ud where ud.department_id = $DEPARTMENT
    and (select count(*) from user_departments other where other.user_id = ud.user_id) = 1")"
  OPERATOR="$(value "select min(id) from users where role = 'OPERATOR'")"
  ADMIN="$(value "select min(id) from users where role = 'ADMIN'")"
  [[ -n "$DEPARTMENT" && -n "$TECHNICIAN" && -n "$OPERATOR" && -n "$ADMIN" ]] || fail "a la base le faltan usuarios"
  read_tokens "$OPERATOR" "$TECHNICIAN" "$ADMIN"

  echo "== $SIZE · planes de las consultas"
  node "$HERE/explain.mjs" "$DB" "$DB_NAME" "$DEPARTMENT" "$OUT/$SIZE"

  # Una detrás de otra, nunca a la vez: competirían por la CPU. Se alterna cuál va primero, para que el orden no favorezca
  for ((rep = 1; rep <= REPETITIONS; rep++)); do
    order="before after"; if ((rep % 2 == 0)); then order="after before"; fi
    for version in $order; do
      start_app "$version"
      load "$OPERATOR_TOKEN" "departmentId=$DEPARTMENT" "$START" 0 >/dev/null
      measure "$rep" "$version" operator-default "$OPERATOR_TOKEN" "departmentId=$DEPARTMENT"
      measure "$rep" "$version" operator-active "$OPERATOR_TOKEN" "departmentId=$DEPARTMENT&statuses=ASSIGNED&statuses=IN_PROGRESS"
      measure "$rep" "$version" technician "$TECHNICIAN_TOKEN" ""
      measure "$rep" "$version" operator-100 "$OPERATOR_TOKEN" "departmentId=$DEPARTMENT&pageSize=100"
      if [[ $rep == 1 ]]; then
        echo "== $SIZE · respuestas de $version"
        node "$HERE/pages.mjs" "http://$(docker port "$APP" 8080 | head -n 1)" "$DEPARTMENT" "$OUT/$SIZE/paginas-$version.json"
      fi
    done
    if [[ $rep == 1 ]]; then
      cmp "$OUT/$SIZE/paginas-before.json" "$OUT/$SIZE/paginas-after.json" || fail "las dos versiones no responden lo mismo"
      echo "   Las dos versiones responden lo mismo."
    fi
  done
done

echo
node "$HERE/summary.mjs" "$OUT" "${NOTE}Antes: $BEFORE. Después: $AFTER. $REPETITIONS repeticiones de $MEASURE s, con 10 usuarios y una petición por segundo cada uno."
echo "Ha tardado $(((SECONDS - began) / 60)) min. Resultados en $OUT/"
