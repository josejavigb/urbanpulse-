#!/usr/bin/env bash
# Ejecuta una condición de un experimento con el kit de k6 (spec shared/002, decisiones 7 a 9; DD-007, "Contrato del kit").
#
#   scripts/performance/run.sh <experimento> [repeticiones=3] [--condition base] [--size 10000] [--only op1,op2]
#                              [--idle-timeout 300] [--no-build]
#
# Antes de cada repetición: para el backend, restaura la base de referencia (scripts/volume-data), lo arranca contra
# urbanpulse_bench con dev,perf y la configuración de la condición, y escribe meta.json. Antes de cada operación, espera
# al reposo. Resultados en scripts/performance/results/<experimento>/<condición>/<UTC>-r<n>/<operación>/.
#
# Necesita: docker compose --profile app --profile observability up -d, JWT_PRIVATE_KEY y JWT_PUBLIC_KEY exportadas (las mismas del backend) y la
# plantilla urbanpulse_ref_<size> generada y verificada (node scripts/volume-data/volume.mjs generate --size <size>).
#
# Una condición puede pedir dos cambios en la base de mediciones, después de restaurarla y antes de arrancar el backend
# (experimento 4, kit/prepare.mjs): dropQueryIndexes borra los índices de la migración de la 014 y seedC5 siembra los
# adjuntos y comentarios de C5. Lo que cambió queda en meta.json (databaseChanges). Sin esos campos, todo sigue igual.
#
# ACCOUNTS=volume (por defecto) entra con una cuenta generada por VU (las de la carga por SQL que tienen contraseña);
# ACCOUNTS=dev, con las del perfil dev, compartidas: solo para ensayar. Queda en meta.json.
set -euo pipefail

# Git Bash en Windows convierte las rutas que empiezan por / (como /scripts/...) en rutas de Windows al llamar a docker, y
# k6 no encuentra el script. En Linux y macOS no hace nada
export MSYS_NO_PATHCONV=1

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

fail() { echo "run.sh: $*" >&2; exit 1; }

[[ $# -ge 1 ]] || fail "uso: run.sh <experimento> [repeticiones=3] [--condition base] [--size 10000] [--only op1,op2] [--idle-timeout 300] [--no-build]"
EXPERIMENT="$1"; shift
REPETITIONS=3
if [[ $# -ge 1 && "$1" =~ ^[0-9]+$ ]]; then REPETITIONS="$1"; shift; fi
CONDITION=base SIZE=10000 ONLY="" IDLE_TIMEOUT=300 BUILD=1
while [[ $# -gt 0 ]]; do
  case "$1" in
    --condition) CONDITION="$2"; shift 2 ;;
    --size) SIZE="$2"; shift 2 ;;
    --only) ONLY="$2"; shift 2 ;;
    --idle-timeout) IDLE_TIMEOUT="$2"; shift 2 ;;
    --no-build) BUILD=0; shift ;;
    *) fail "opción desconocida: $1" ;;
  esac
done

EXP_DIR="scripts/performance/$EXPERIMENT"
CONFIG="$EXP_DIR/operations.json"
[[ -f "$CONFIG" ]] || fail "no existe $CONFIG"
PROMETHEUS_URL="${PROMETHEUS_URL:-http://127.0.0.1:9090}"
API_URL="${API_URL:-http://localhost:8080}"
DATABASE=urbanpulse_bench
PROFILES=dev,perf

ACCOUNTS="${ACCOUNTS:-volume}"

# Lee del JSON del experimento el script, los parámetros y, de la condición, sus operaciones, si publica histogramas y su
# configuración del backend. Los valores van como argumentos, nunca dentro del código de node.
read_config() { node -e '
  const [file, condition, only] = process.argv.slice(1);
  const c = JSON.parse(require("fs").readFileSync(file, "utf8"));
  const cond = c.conditions[condition];
  if (!cond) { console.error(`Condición desconocida: ${condition} (${Object.keys(c.conditions).join(", ")})`); process.exit(1); }
  const wanted = only ? only.split(",") : null;
  if (wanted) for (const o of wanted) if (!cond.operations.includes(o)) { console.error(`La condición ${condition} no mide ${o}`); process.exit(1); }
  const ops = c.order.filter(o => cond.operations.includes(o) && (!wanted || wanted.includes(o)));
  console.log(c.script); console.log(ops.join(",")); console.log(JSON.stringify(c.parameters || {}));
  console.log(cond.histograms === false ? "false" : "true"); console.log(cond.springApplicationJson || "");
  console.log(cond.dropQueryIndexes === true ? "true" : "false"); console.log(cond.seedC5 === true ? "true" : "false");
' "$CONFIG" "$CONDITION" "$ONLY"; }
# Sin mapfile, que no existe en el bash 3.2 de macOS
CFG=()
while IFS= read -r line; do CFG+=("$line"); done < <(read_config || true)
[[ ${#CFG[@]} -ge 4 ]] || fail "no se pudo leer $CONFIG"
SCRIPT="${CFG[0]}"; OPERATIONS="${CFG[1]}"; PARAMS="${CFG[2]}"; HISTOGRAMS="${CFG[3]}"; SPRING_JSON="${CFG[4]:-}"
DROP_INDEXES="${CFG[5]:-false}"; SEED_C5="${CFG[6]:-false}"
[[ -n "$OPERATIONS" ]] || fail "ninguna operación que medir"

# Comprobaciones previas: sin ellas no se mide (criterio 8)
[[ -n "${JWT_PRIVATE_KEY:-}" && -n "${JWT_PUBLIC_KEY:-}" ]] \
  || fail "exporta JWT_PRIVATE_KEY y JWT_PUBLIC_KEY (las mismas con las que arrancaste el backend; se generan con node scripts/jwt-keys.mjs)"
curl -fsS "$PROMETHEUS_URL/-/ready" >/dev/null 2>&1 \
  || fail "Prometheus no responde en $PROMETHEUS_URL: levanta el perfil observability (docker compose --profile observability up -d)"
docker compose ps --status running --services 2>/dev/null | grep -qx postgres \
  || fail "PostgreSQL no está arrancado (docker compose up -d)"
# Las estadísticas por tabla de PostgreSQL son de cada base: el exportador lee la que se mide, no la de desarrollo.
# Se queda así al terminar; docker compose --profile observability up -d postgres-exporter lo devuelve a la de siempre
POSTGRES_EXPORTER_DB_NAME="$DATABASE" docker compose --profile observability up -d --no-deps postgres-exporter >/dev/null \
  || fail "no se pudo apuntar postgres-exporter a $DATABASE"

if [[ $BUILD -eq 1 ]]; then
  echo "Construyendo la imagen del backend con el código actual…"
  docker compose --profile app build backend >/dev/null || fail "no se pudo construir la imagen del backend"
fi

wait_backend() {
  for _ in $(seq 1 90); do
    curl -fs "$API_URL/api/v1/categories" >/dev/null 2>&1 && return 0
    # Si el contenedor ya ha terminado, no hay nada que esperar
    [[ "$(docker inspect -f '{{.State.Status}}' urbanpulse-backend 2>/dev/null)" == "exited" ]] && return 1
    sleep 2
  done
  return 1
}

RESULTS_ROOT="scripts/performance/results"
for ((rep = 1; rep <= REPETITIONS; rep++)); do
  RUN_ID="$(date -u +%Y%m%dT%H%M%SZ)-r$rep"
  REL="$EXPERIMENT/$CONDITION/$RUN_ID"
  DIR="$RESULTS_ROOT/$REL"
  mkdir -p "$DIR"
  echo "== $EXPERIMENT · $CONDITION · repetición $rep de $REPETITIONS ($RUN_ID)"

  docker compose stop backend >/dev/null 2>&1 || true
  node scripts/volume-data/volume.mjs restore "$SIZE" || fail "no se pudo restaurar urbanpulse_ref_$SIZE (¿generada y verificada?)"
  # Cambios de la condición en la base (experimento 4): después del restore y antes de que arranque el backend
  PREPARE_ARGS=(); K6_ENV=(); META_CHANGES=()
  [[ "$DROP_INDEXES" == true ]] && PREPARE_ARGS+=(--drop-indexes)
  [[ "$SEED_C5" == true ]] && PREPARE_ARGS+=(--seed-c5)
  if [[ ${#PREPARE_ARGS[@]} -gt 0 ]]; then
    node scripts/performance/kit/prepare.mjs --database "$DATABASE" "${PREPARE_ARGS[@]}" --out "$DIR/prepared.json" \
      || fail "no se pudo preparar la base de mediciones (repetición $rep)"
    while IFS= read -r line; do [[ -n "$line" ]] && K6_ENV+=(-e "${line%$'\r'}"); done \
      < <(node scripts/performance/kit/prepare.mjs --k6-env "$DIR/prepared.json")
    META_CHANGES=(--database-changes "$DIR/prepared.json")
  fi
  # Con otra base, también otros adjuntos: la conciliación sigue activa y borra los ficheros sin fila (spec incidents/019)
  BACKEND_DB_NAME="$DATABASE" SPRING_PROFILES_ACTIVE="$PROFILES" SPRING_APPLICATION_JSON="$SPRING_JSON" \
  BACKEND_ATTACHMENTS_VOLUME=urbanpulse_bench_attachments \
  URBANPULSE_STORAGE_S3_BUCKET=urbanpulse-bench-attachments \
    docker compose --profile app up -d --no-build object-store backend >/dev/null || fail "no se pudo arrancar el backend"
  wait_backend || fail "el backend no responde en $API_URL (docker compose logs backend)"

  node scripts/performance/kit/meta.mjs start "$DIR/meta.json" --experiment "$EXPERIMENT" --condition "$CONDITION" \
    --repetition "$rep" --run-id "$RUN_ID" --size "$SIZE" --database "$DATABASE" --profiles "$PROFILES" \
    --params "$PARAMS" --operations "$OPERATIONS" --spring-application-json "$SPRING_JSON" --accounts "$ACCOUNTS" \
    ${META_CHANGES[@]+"${META_CHANGES[@]}"} || fail "no se pudo escribir meta.json"

  IFS=',' read -ra OPS <<< "$OPERATIONS"
  # En la primera espera tras arrancar el backend se comprueba también que la condición se ha aplicado (histogramas)
  CHECK_HISTOGRAMS=(--expect-histograms "$HISTOGRAMS")
  for op in "${OPS[@]}"; do
    node scripts/performance/kit/idle.mjs --prometheus "$PROMETHEUS_URL" --since "$(date +%s)" --timeout "$IDLE_TIMEOUT" \
      "${CHECK_HISTOGRAMS[@]}" || fail "sin reposo (o sin la configuración de la condición) antes de $op: no se mide"
    # Con dropQueryIndexes, también se comprueba una vez que los índices no están (como los histogramas)
    if [[ ${#CHECK_HISTOGRAMS[@]} -gt 0 && "$DROP_INDEXES" == true ]]; then
      node scripts/performance/kit/prepare.mjs --check-dropped --database "$DATABASE" \
        || fail "los índices de la migración siguen en $DATABASE: la condición no se ha aplicado"
    fi
    CHECK_HISTOGRAMS=()
    mkdir -p "$DIR/$op"
    echo "-- $op"
    set +e
    docker compose --profile loadtest run --rm --user "$(id -u):$(id -g)" \
      -e MODE=measure -e ACCOUNTS="$ACCOUNTS" -e OPERATION="$op" -e EXPERIMENT="$EXPERIMENT" \
      -e CONDITION="$CONDITION" -e REPETITION="$rep" -e RESULTS_DIR="/results/$REL/$op" \
      ${K6_ENV[@]+"${K6_ENV[@]}"} \
      k6 run --quiet --out experimental-prometheus-rw --out "json=/results/$REL/$op/samples.json.gz" \
      "/scripts/$EXPERIMENT/$SCRIPT"
    status=$?
    set -e
    # 99: algún umbral no se cumple. Es un resultado que se informa, no un fallo de la ejecución (DD-007)
    if [[ $status -ne 0 && $status -ne 99 ]]; then fail "k6 terminó con $status en $op (repetición $rep)"; fi
    # Un error HTTP en la preparación invalida la repetición: no se informa como resultado
    node scripts/performance/kit/smoke.mjs --setup-only "$DIR/$op/summary.json" \
      || fail "la preparación de $op tuvo errores HTTP (repetición $rep): no vale como medida"
    [[ $status -eq 99 ]] && echo "   ($op no cumple algún SLO en esta repetición: queda en summary.json)"
  done
  node scripts/performance/kit/meta.mjs finish "$DIR/meta.json"
done

echo "Resultados en $RESULTS_ROOT/$EXPERIMENT/$CONDITION/. Tabla: node scripts/performance/kit/report.mjs $RESULTS_ROOT/$EXPERIMENT/$CONDITION"
echo "El backend sigue con la configuración de la medición (urbanpulse_bench, dev,perf y la de la condición)."
echo "Para volver al de siempre: docker compose --profile app up -d backend"
