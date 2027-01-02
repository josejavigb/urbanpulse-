# Pruebas de carga con k6

El kit común de la etapa 3 (spec [`shared/002`](../../docs/specs/shared/002-kit-k6-y-linea-base/spec.md), DD-007, ADR-0027). Con él, cada experimento se ejecuta igual:

- mismas cuentas y mismas etiquetas;
- fases de calentamiento y medida;
- umbrales sacados de los SLO;
- resultados con su `meta.json`;
- antes de cada repetición, la base de referencia restaurada y el sistema en reposo.

| Carpeta | Qué es |
|---|---|
| `kit/` | Lo común. Los `.mjs` son lógica pura (los importan k6 y Node, y tienen tests `node:test`); los `.js`, solo k6 |
| `run.sh` | Ejecuta una condición de un experimento: restaura, arranca el backend, espera al reposo y mide |
| `exp1-baseline/` | Experimento 1: línea base de las ocho operaciones (Nacho) |
| `exp3-spike/` | Experimento 3: pico de altas mientras se consulta el mapa, y recuperación (Javi). Diseño y análisis en `block2/spike-*.mjs` y en `docs/informe-calidad/exp3-pico.md` |
| `exp4-volume/` | Experimento 4: volumen de datos e índices (José y Fernando). Variantes de C1, C2, C4 y C5 y el alta, con y sin los índices de la 014 |
| `block2/` | Preparación de los experimentos 2 y 3 (Juanjo): escenarios y análisis, sin HTTP |
| `smoke/` | La prueba de humo del entorno de observabilidad (spec `shared/001`). No usa el kit |
| `audit-cache/` | Tiempo en cada estado del servicio de auditoría, sin caché y con ella (spec [`lifecycle/025`](../../docs/specs/lifecycle/025-cache-de-indicadores/plan.md#la-medición)). No usa el kit ni Docker Compose: tiene sus propios contenedores |
| `panel-cache/` | Indicadores del panel, sin caché y con ella (spec [`search/015`](../../docs/specs/search/015-cache-de-indicadores/plan.md#la-medición)). No usa el kit ni Docker Compose: tiene sus propios contenedores |
| `inbox-department/` | Bandeja por departamento, antes y después de filtrar por lotes (spec [`search/019`](../../docs/specs/search/019-departamento-por-lotes/plan.md#la-medición)). No usa el kit ni Docker Compose: tiene sus propios contenedores |
| `results/` | Resultados de cada repetición. Ignorada por git: solo se suben las tablas finales, a `docs/informe-calidad/resultados/` |

## Medir

```bash
set -a; eval "$(node scripts/jwt-keys.mjs)"; set +a      # el mismo par para todo el ensayo
docker compose --profile app --profile observability up -d --build
node scripts/volume-data/volume.mjs generate --size 10000 # una vez: la base de referencia (José)
scripts/performance/run.sh exp1-baseline 3                # condición base, tres repeticiones (~70 min)
scripts/performance/run.sh exp1-baseline 3 --condition sin-histogramas
node scripts/performance/kit/report.mjs scripts/performance/results/exp1-baseline/base \
  --compare scripts/performance/results/exp1-baseline/sin-histogramas
```

El perfil `app` también arranca `audit-service`, así que hace falta `AUDIT_SERVICE_KEY` en `.env` (spec `lifecycle/020`).

Se mide con `URBANPULSE_AUDIT_MODE=remote`, el valor por defecto en Docker Compose, y con `audit-service` levantado, que es como funciona la aplicación. `local` solo sirve como condición extra para ver cuánto cuesta el envío: se pone `{"urbanpulse":{"audit":{"mode":"local"}}}` en el `springApplicationJson` de la condición, que el kit guarda en `meta.json`.

**Estadísticas de PostgreSQL.** Las de cada tabla (lecturas secuenciales y por índice) son de cada base, así que `run.sh` apunta `postgres-exporter` a la que mide (`urbanpulse_bench`) antes de la primera repetición y lo deja así. Para volver a ver la de desarrollo: `docker compose --profile observability up -d postgres-exporter`. Con un `run.sh` anterior a este cambio, como el de la `v0.2.1`, hazlo a mano antes de medir: `DB_NAME=urbanpulse_bench docker compose --profile observability up -d --no-deps --force-recreate postgres-exporter`.

**Git Bash en Windows.** `run.sh` exporta `MSYS_NO_PATHCONV=1` al empezar: sin ello, Git Bash convierte `/scripts/...` en `C:/Program Files/Git/scripts/...` al llamar a Docker y k6 termina con 255 en la primera operación. En Linux y macOS no hace nada. Si lanzas `docker compose run` a mano desde Git Bash, expórtala tú.

`run.sh <experimento> [repeticiones=3] [--condition base] [--size 10000] [--only op1,op2] [--idle-timeout 300] [--no-build]`.

**Cambios de la condición en la base** (experimento 4). Una condición de `operations.json` puede llevar dos campos opcionales; sin ellos, `run.sh` hace lo mismo que antes:

| Campo | Qué hace, después del `restore` y antes de arrancar el backend |
|---|---|
| `dropQueryIndexes` | Borra los índices de `V202612051820__incidents_add_query_indexes.sql` (los nombres salen de la propia migración, `scripts/volume-data/lib/query-indexes.mjs`) y comprueba que ya no están. Antes de la primera operación lo vuelve a comprobar. El índice de `reporter_created` no se toca |
| `seedC5` | Siembra `attachments` y `comments` con `seedSql` (la misma que usa `explain.mjs`): 2.000 de cada en la incidencia de C5 y 20 en cada una de las 5.000 primeras. Comprueba que el usuario 1 existe y que quedaron las filas |

Los dos los hace `kit/prepare.mjs`, que solo acepta la base de mediciones (nunca una plantilla ni la de desarrollo). Escribe `prepared.json` en la carpeta de la repetición; `meta.json` lo recoge en `databaseChanges` y k6 recibe de él `C5_INCIDENT_ID`, `DEPARTMENT_ID` (el departamento con más asignaciones activas, el peor caso de D-L8), `CATEGORY_ID` y `REFERENCE_DATE`.

**Cuentas.** Con `ACCOUNTS=volume` (por defecto), cada VU entra con su propia cuenta generada por la carga por SQL: los ciudadanos y operadores con contraseña. Para eso hace falta una plantilla generada con la versión de `scripts/volume-data` que les da la contraseña del perfil `dev` (spec `shared/002`, decisión 12). Si la plantilla es anterior, `setup()` falla con un mensaje que lo dice. `ACCOUNTS=dev` usa las cuentas del perfil `dev`, compartidas entre VUs: solo sirve para ensayar. Queda anotado en `meta.json`.

En cada repetición:

1. para el backend y restaura `urbanpulse_ref_<size>` en `urbanpulse_bench` (`scripts/volume-data`);
2. arranca el backend contra esa base con `dev,perf`, la configuración de la condición y un volumen y un depósito de adjuntos propios de las mediciones;
3. escribe `meta.json`;
4. por cada operación, espera al reposo (`kit/idle.mjs`) y ejecuta k6. En la primera espera comprueba también que la condición se ha aplicado (histogramas activos o apagados).

Si algo falla, no mide y dice por qué:
- faltan `JWT_PRIVATE_KEY` o `JWT_PUBLIC_KEY`;
- Prometheus no responde;
- la plantilla no existe o no está verificada;
- el backend no arranca;
- no hay reposo, o la condición no se ha aplicado;
- la preparación de una operación tuvo errores HTTP.

**Adjuntos de las mediciones.** La conciliación de adjuntos sigue activa, cada 10 minutos, como en la línea base, y borra los ficheros de más de 24 h que no tienen fila en su base de datos. Por eso `run.sh` no usa los adjuntos de siempre. Si arrancas a mano el backend contra `urbanpulse_bench`, pon también estas dos variables; sin ellas, puede borrar los adjuntos de tu base de datos:

```bash
BACKEND_DB_NAME=urbanpulse_bench \
BACKEND_ATTACHMENTS_VOLUME=urbanpulse_bench_attachments \
URBANPULSE_STORAGE_S3_BUCKET=urbanpulse-bench-attachments \
  docker compose --profile app up -d object-store backend
```

El código de salida 99 de k6 (algún umbral no se cumple) no es un fallo: es un resultado y queda en `summary.json`.

Mide en una sola máquina, con lo demás cerrado. `meta.json` anota la máquina y los límites de CPU de los contenedores (riesgo R-1 del DD-007).

## Medir la caché de auditoría

```bash
bash scripts/performance/audit-cache/run.sh --quick   # unos 2 minutos: solo comprueba que funciona
bash scripts/performance/audit-cache/run.sh           # la medición, alrededor de 1 h 40 min
```

Mide el último commit, no los cambios sin guardar. Conviene no tener nada más en marcha: competiría por la CPU.

## Medir la caché del panel

```bash
bash scripts/performance/panel-cache/run.sh --quick    # unos 4 minutos: solo comprueba que funciona
bash scripts/performance/panel-cache/run.sh            # la medición, alrededor de 1 h 35 min
bash scripts/performance/panel-cache/run.sh --distinct # solo el operador con filtros distintos, unos 25 minutos
```

Mide el último commit, no los cambios sin guardar. Conviene no tener nada más en marcha: competiría por la CPU.

## Medir la bandeja por departamento

```bash
bash scripts/performance/inbox-department/run.sh --quick # unos 3 minutos: solo comprueba que funciona
bash scripts/performance/inbox-department/run.sh         # la medición, alrededor de 1 h 40 min
bash scripts/performance/inbox-department/run.sh --clean # borra sus contenedores, red, volumen e imágenes
```

Compara el último commit con el de `develop` del que sale la rama; otro se elige con `BEFORE=<commit>`. Conserva los datos en su volumen (unos 5 GB), para no volver a cargarlos.

## Resultados

```
results/<experimento>/<condición>/<UTC>-r<n>/
  meta.json                 código, datos (huella de dataset_info), versiones, máquina, parámetros y SLO
  <operación>/summary.json  resumen de k6: la fuente de los percentiles que se informan
  <operación>/samples.json.gz  todas las muestras, para las ventanas
```

- `node kit/report.mjs <carpeta de la condición>` hace la tabla: mediana y rango de p50, p95 y p99 entre repeticiones, peticiones por segundo, errores, fallos funcionales y el SLO de cada repetición. Las repeticiones que no terminaron se descartan y se nombran.
- `node kit/windows.mjs <samples.json.gz>` da las ventanas de 10 s, en el formato del adaptador de `block2` (ver abajo).
- `node kit/privacy.mjs <carpeta>` comprueba que nada lleva ids, la etiqueta `url` ni tokens.

## Usar el kit en otro experimento

Crea `scripts/performance/<experimento>/` con un script de k6 y un `operations.json`. Este último lleva:
- `script`;
- `order`;
- `parameters`;
- `conditions`, con las `operations` y el `springApplicationJson` de cada condición.

`run.sh` lanza un k6 por cada operación de la condición, con `OPERATION=<operación>` y `MODE=measure`, después de esperar al reposo. Si tu experimento mezcla operaciones en una sola ejecución (como el 2), declara una sola entrada en `order` y en `operations` y lee el resto de su configuración en su script. El kit te da:

| Módulo | Qué |
|---|---|
| `kit/config.js` | `BASE_URL`, `EXPERIMENT`, `CONDITION`, `REPETITION`, `MODE` (`measure`/`smoke`), `ACCOUNTS` (`volume`/`dev`) y `RESULTS_DIR`, desde el entorno |
| `kit/accounts.mjs` | Las cuentas de prueba y `accountFor(lista, __VU)`. `volume`: los ciudadanos y operadores generados que pueden entrar con la contraseña del perfil `dev`; `dev`: las cuentas del perfil `dev` |
| `kit/auth.js` | `loginAll(cuentas)` en `setup()` (fuera de lo medido) y `tokenFor(tokens, rol)` en cada VU |
| `kit/operations.js` | Una función por operación del DD-007, con sus *checks*: `login`, `myIncidents`, `incidentDetail`, `notifications`, `staffInbox`, `incidentMap`, `createIncident`, `validateIncident`; y `collectIds`/`activeCategoryIds` para la preparación |
| `kit/scenarios.mjs` | `phased(operación, { vus, warmup, measure, exec, tags })`, que da dos escenarios `constant-vus` (calentamiento y medida); `buildOptions` (umbrales, estadísticas del resumen y etiquetas de sistema). Rechaza una ejecución de más de 50 minutos, contando los `stages` de las rampas: los tokens duran 1 h y el kit todavía no los renueva |
| `kit/pacing.js` | `paced(segundos, fn)`: el *pacing* del modelo cerrado |
| `kit/summary.js` | `handleSummaryTo(dir)`: escribe `summary.json` sin los tokens |
| `kit/slo.mjs` | La tabla de SLO del DD-007 y `thresholdsFor(operaciones, { baseline })` |

Si tu experimento usa otro ejecutor (`ramping-arrival-rate`, por ejemplo), construye tus escenarios con las mismas etiquetas de escenario y pásalos a `buildOptions`.

### Etiquetas

- **`operation`** en cada petición: los nombres del DD-007 (`create_incident`, `incident_map`…); `setup` para lo que no se mide. Los nombres internos de `block2` (`create`, `map`) se traducen en su adaptador.
- **`name`**: la ruta como plantilla (`/api/v1/incidents/{id}`).
- **En cada escenario:** `experiment`, `condition`, `repetition` y `phase` (`warmup`, `measure` o las fases propias de tu experimento). Para las ventanas, `load` y `load_unit` si tu escenario tiene niveles de carga, y `stable` (`true`/`false`) si no basta con `phase=measure`.
- **Sin `url`:** el kit la quita de las etiquetas de sistema porque lleva ids y multiplicaría las series de Prometheus (riesgo R-3).

### Errores y fallos funcionales

Solo los 5xx y los errores de red cuentan en `http_req_failed`. Un 4xx inesperado es un fallo funcional: lo cuenta el *check* de la operación, por separado (DD-007, 7.2).

### Ventanas para `block2`

`windows.mjs` devuelve, por serie (escenario, operación, fase y nivel de carga; dos niveles nunca se mezclan) y ventana de 10 s:

```js
{ operation, scenario, phase, loadUnit, load, stable, startSeconds, endSeconds, startMs, endMs, complete, verifiable,
  metrics: { samples, p50Ms, p95Ms, p99Ms, throughputRps, errorRate, droppedIterations, dropRate } }
```

- Los percentiles usan el mismo estimador que k6.
- Con menos de 100 muestras, `verifiable` es `false`; una ventana de menos de 10 s (la última de una serie) tiene `complete: false`.
- Los descartes (`dropped_iterations`) se conservan aunque la serie no tenga ninguna respuesta: la ventana sale sin latencias y con sus descartes.
- Las ventanas salen de las muestras en bruto, nunca de Prometheus (lee cada 15 s).

## Humo en el CI

El job `performance-smoke` ejecuta las ocho operaciones de `exp1-baseline` con `MODE=smoke`, es decir, 1 VU y 10 s cada una, contra el backend del job. Falla si alguna tiene errores o fallos funcionales (`kit/smoke.mjs`); la latencia solo se informa.

Para probarlo en local, con el backend en el perfil `dev`:

```bash
docker compose --profile loadtest run --rm -e MODE=smoke -e ACCOUNTS=dev -e OPERATION=staff_inbox -e K6_OUT= \
  k6 run /scripts/exp1-baseline/baseline.js
```

Tests del kit: `node --test 'scripts/performance/kit/**/*.test.mjs'`.
