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
# Necesita: docker compose --profile app --profile observability up -d, JWT_SECRET exportado (el mismo del backend) y la
# plantilla urbanpulse_ref_<size> generada y verificada (node scripts/volume-data/volume.mjs generate --size <size>).
set -euo pipefail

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

# Lee del JSON del experimento: el script, los parámetros y, de la condición, sus operaciones y su configuración
read_config() { node -e "
  const c = JSON.parse(require('fs').readFileSync('$CONFIG', 'utf8'));
  const cond = c.conditions['$CONDITION'];
  if (!cond) { console.error('Condición desconocida: $CONDITION (' + Object.keys(c.conditions).join(', ') + ')'); process.exit(1); }
  const only = '$ONLY' ? '$ONLY'.split(',') : null;
  const ops = c.order.filter(o => cond.operations.includes(o) && (!only || only.includes(o)));
  if (only) for (const o of only) if (!cond.operations.includes(o)) { console.error('La condición $CONDITION no mide ' + o); process.exit(1); }
  console.log(c.script); console.log(ops.join(',')); console.log(JSON.stringify(c.parameters || {}));
  console.log(cond.springApplicationJson || '');"; }
mapfile -t CFG < <(read_config) || true
[[ ${#CFG[@]} -ge 3 ]] || fail "no se pudo leer $CONFIG"
SCRIPT="${CFG[0]}"; OPERATIONS="${CFG[1]}"; PARAMS="${CFG[2]}"; SPRING_JSON="${CFG[3]:-}"
[[ -n "$OPERATIONS" ]] || fail "ninguna operación que medir"

# Comprobaciones previas: sin ellas no se mide (criterio 8)
[[ -n "${JWT_SECRET:-}" ]] || fail "exporta JWT_SECRET (el mismo con el que arrancaste el backend)"
curl -fsS "$PROMETHEUS_URL/-/ready" >/dev/null 2>&1 \
  || fail "Prometheus no responde en $PROMETHEUS_URL: levanta el perfil observability (docker compose --profile observability up -d)"
docker compose ps --status running --services 2>/dev/null | grep -qx postgres \
  || fail "PostgreSQL no está arrancado (docker compose up -d)"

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
  BACKEND_DB_NAME="$DATABASE" SPRING_PROFILES_ACTIVE="$PROFILES" SPRING_APPLICATION_JSON="$SPRING_JSON" \
    docker compose --profile app up -d --no-build backend >/dev/null || fail "no se pudo arrancar el backend"
  wait_backend || fail "el backend no responde en $API_URL (docker compose logs backend)"

  node scripts/performance/kit/meta.mjs start "$DIR/meta.json" --experiment "$EXPERIMENT" --condition "$CONDITION" \
    --repetition "$rep" --run-id "$RUN_ID" --size "$SIZE" --database "$DATABASE" --profiles "$PROFILES" \
    --params "$PARAMS" --operations "$OPERATIONS" --spring-application-json "$SPRING_JSON" \
    || fail "no se pudo escribir meta.json"

  IFS=',' read -ra OPS <<< "$OPERATIONS"
  for op in "${OPS[@]}"; do
    node scripts/performance/kit/idle.mjs --prometheus "$PROMETHEUS_URL" --since "$(date +%s)" --timeout "$IDLE_TIMEOUT" \
      || fail "sin reposo antes de $op: no se mide"
    mkdir -p "$DIR/$op"
    echo "-- $op"
    set +e
    docker compose --profile loadtest run --rm --user "$(id -u):$(id -g)" \
      -e MODE=measure -e ACCOUNTS="${ACCOUNTS:-volume}" -e OPERATION="$op" -e EXPERIMENT="$EXPERIMENT" \
      -e CONDITION="$CONDITION" -e REPETITION="$rep" -e RESULTS_DIR="/results/$REL/$op" \
      k6 run --quiet --out experimental-prometheus-rw --out "json=/results/$REL/$op/samples.json.gz" \
      "/scripts/$EXPERIMENT/$SCRIPT"
    status=$?
    set -e
    # 99: algún umbral no se cumple. Es un resultado que se informa, no un fallo de la ejecución (DD-007)
    if [[ $status -ne 0 && $status -ne 99 ]]; then fail "k6 terminó con $status en $op (repetición $rep)"; fi
    [[ $status -eq 99 ]] && echo "   ($op no cumple algún SLO en esta repetición: queda en summary.json)"
  done
  node scripts/performance/kit/meta.mjs finish "$DIR/meta.json"
done

echo "Resultados en $RESULTS_ROOT/$EXPERIMENT/$CONDITION/. Tabla: node scripts/performance/kit/report.mjs $RESULTS_ROOT/$EXPERIMENT/$CONDITION"
