# Plan · 002 · Kit común de k6 y línea base de las operaciones

Spec: [spec.md](spec.md)

Dos PR (decisión 16):
- **PR 1 (pasos 1 a 12):** el kit, `run.sh`, `exp1-baseline`, Compose, el humo en el CI y un ensayo sobre `develop`, con `Refs #237`. El paso 12 necesita la PR de José con las cuentas de la decisión 12. Los pasos 1 a 11 no dependen de ella.
- **PR 2 (paso 13):** la medición oficial sobre la `v0.2.0`, con `Closes #237`.

Convención de ficheros:
- La lógica pura va en módulos `.mjs` que importan tanto k6 como Node, y se prueban con `node:test`, como `block2`.
- Lo que solo corre en k6 (peticiones, escenarios, `handleSummary`) va en `.js`.
- Si k6 1.2.2 no importa `.mjs`, se usan `.js` con un `package.json` `{"type": "module"}` en `scripts/performance/kit/`. Se comprueba en el paso 1.

## Pasos

### 1. Compose, `.gitignore` y arreglo del humo

- Ficheros:
  - `docker-compose.yml`:
    - el servicio `k6` gana el volumen `./scripts/performance/results:/results`, de lectura y escritura; el de los scripts sigue `:ro`;
    - el backend usa `DB_URL: jdbc:postgresql://postgres:5432/${BACKEND_DB_NAME:-${DB_NAME:-urbanpulse}}`.
  - `.gitignore`: `scripts/performance/results/`.
  - `scripts/performance/smoke/smoke.js`: `http.setResponseCallback(…)` pasa de `setup()` al contexto de inicio.
  - `scripts/performance/kit/probe.mjs` (temporal, se borra en este paso): comprueba que k6 importa un `.mjs`.
- Test que lo demuestra:
  - `docker compose --profile app --profile observability --profile loadtest config` sin errores;
  - el job `observability` del CI sigue en verde (sus comprobaciones de perfiles);
  - con el entorno levantado, `docker compose --profile loadtest run --rm k6 run /scripts/smoke/smoke.js` termina en verde;
  - un `touch` desde el contenedor de k6 en `/results` funciona;
  - con `BACKEND_DB_NAME=urbanpulse_bench`, el backend arranca contra esa base y el de siempre sigue en `urbanpulse`.
- Verificar: `docker compose --profile app --profile observability up -d && docker compose --profile loadtest run --rm k6 run /scripts/smoke/smoke.js`
- [x] Hecho

### 2. Tabla de SLO y umbrales (criterio 1)

- Ficheros:
  - `scripts/performance/kit/slo.mjs`: `SLO_VERSION` (`2026-12-08`), los grupos de 7.2 del DD-007 (lecturas, mapa, escrituras e inicio de sesión), la operación → grupo de las ocho operaciones, y `thresholdsFor(operations, { baseline })`. Genera, por operación y sobre `phase:measure`:
    - `http_req_duration` con `p(50)`, `p(95)` y `p(99)`;
    - `http_req_failed` y `checks` (`rate==0` y `rate==1` con `baseline`);
    - todos con `abortOnFail: false`.
  - `scripts/performance/kit/slo.test.mjs`.
- Test que lo demuestra: `slo.test.mjs`:
  - `incident_map` tiene `p(50)<300`, `p(95)<800` y `p(99)<1500` sobre `http_req_duration{operation:incident_map,phase:measure}`;
  - cada una de las ocho operaciones tiene su grupo;
  - ningún umbral aborta;
  - una operación desconocida lanza un error.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 3. Configuración, inicio de sesión y operaciones de k6

- Ficheros:
  - `scripts/performance/kit/config.js`: `BASE_URL`, `EXPERIMENT`, `CONDITION`, `REPETITION`, `MODE` (`measure` o `smoke`) y `ACCOUNTS` (`volume` o `dev`), desde `__ENV`, con valores por defecto y validación.
  - `scripts/performance/kit/accounts.mjs` (puro, con test):
    - las cuentas de cada conjunto: `volume` son los ciudadanos y operadores generados de la decisión 12; `dev` son las del perfil `dev`, para el humo del CI;
    - `accountFor(list, vu)`: reparto por `__VU`, con vuelta al principio si hay más VUs que cuentas.
  - `scripts/performance/kit/auth.js`: `loginAll(accounts)` con `operation=setup`, que falla con un mensaje claro si alguna cuenta no entra (spec, decisión 12), y `tokenFor(tokens, role)`.
  - `scripts/performance/kit/http.js`:
    - `http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }))` en el contexto de inicio;
    - una función `request(method, path, { token, body, operation, name })` que pone las etiquetas `operation` y `name` (ruta como plantilla) y nunca escribe el token.
  - `scripts/performance/kit/operations.js`: una función por operación del DD-007, cada una con sus *checks* propios. Por ejemplo, `create_incident` espera 201 y `Location`, `incident_map` espera 200 con `items` y `truncated`, y `validate_incident` espera 200 y `status = VALIDATED`.
  - `scripts/performance/kit/accounts.test.mjs`.
- Test que lo demuestra:
  - `accounts.test.mjs`: reparto por VU, vuelta al principio y los dos conjuntos;
  - un script de prueba temporal que llama una vez a cada operación contra el entorno local con `ACCOUNTS=dev` termina con todos los *checks* en verde.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'` y `docker compose --profile loadtest run --rm -e ACCOUNTS=dev k6 run /scripts/kit/try-operations.js` (el script de prueba se borra al acabar el paso).
- [x] Hecho

### 4. Fases, *pacing*, etiquetas de sistema y resumen

- Ficheros:
  - `scripts/performance/kit/scenarios.mjs` (puro, con test):
    - `phased(operation, { vus, warmup, measure, exec, tags })`: dos escenarios `constant-vus`, `<operation>_warmup` y `<operation>_measure` (este con `startTime` = la duración del calentamiento), con las etiquetas `experiment`, `phase`, `condition` y `repetition`;
    - `options(...)`: escenarios, umbrales de `slo.mjs`, `summaryTrendStats` = `med`, `p(95)`, `p(99)`, `avg`, `min`, `max` y `count`, y `systemTags` sin `url`.
  - `scripts/performance/kit/pacing.js`: `paced(seconds, fn)`, que espera lo que falte hasta `seconds` después de cada iteración.
  - `scripts/performance/kit/summary.js`: `handleSummaryTo(dir)`, que escribe `summary.json` (y el resumen de texto por la consola) y comprueba que no lleva nada con forma de JWT.
  - `scripts/performance/kit/scenarios.test.mjs`.
- Test que lo demuestra: `scenarios.test.mjs`:
  - la medida empieza al acabar el calentamiento;
  - las etiquetas de cada escenario;
  - `systemTags` no incluye `url` y sí `name`, `status`, `method`, `scenario`, `check` y `expected_response`;
  - `summaryTrendStats`.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 5. Experimento 1: el script de k6 (decisiones 11 y 12)

- Ficheros:
  - `scripts/performance/exp1-baseline/baseline.js`: con `OPERATION` (una de las ocho), `phased` con 10 VUs, 30 s de calentamiento y 2 min de medida, con *pacing* de 1 s (5 s en `validate_incident`). En `MODE=smoke`: 1 VU, 10 s de medida, sin calentamiento y cuentas `dev`. Por operación:
    - `my_incidents`, `notifications` y `create_incident`: el ciudadano de su VU;
    - `incident_detail`: los ids de las incidencias de cada ciudadano, leídos en `setup()` (`operation=setup`);
    - `staff_inbox`, `incident_map` (caja fija de 0,5° sobre el centro de Málaga, `limit=500`) y `validate_incident`: el operador de su VU;
    - `validate_incident`: `setup()` reúne los ids en `REPORTED` por páginas de la bandeja y cada iteración toma el suyo por índice global (`scenario.iterationInTest`). Si se acaban, la prueba se detiene con `exec.test.abort()` y un mensaje. En `MODE=smoke`, `setup()` crea antes las incidencias que necesita.
  - `scripts/performance/exp1-baseline/operations.json`: el orden de las operaciones (primero lecturas y al final escrituras) y qué operaciones mide cada condición (`base`: las ocho; `sin-histogramas`: `staff_inbox` y `create_incident`).
- Test que lo demuestra: con el entorno de desarrollo (perfil `dev`), `MODE=smoke ACCOUNTS=dev` para cada una de las ocho operaciones termina con 0 errores, 0 fallos funcionales y `summary.json` escrito en `/results`.
- Verificar: `for op in $(jq -r '.base[]' scripts/performance/exp1-baseline/operations.json); do docker compose --profile loadtest run --rm -e MODE=smoke -e ACCOUNTS=dev -e OPERATION=$op k6 run /scripts/exp1-baseline/baseline.js || exit 1; done`
- [x] Hecho

### 6. `meta.json` (criterio 6)

- Ficheros:
  - `scripts/performance/kit/meta.mjs` (Node):
    - `buildMeta(inputs)`, puro, arma el `meta.json` de la decisión 8 a partir de datos ya leídos;
    - `collectMeta(...)` los lee: `git rev-parse` y `describe`, cambios sin subir, `dataset_info` con `docker compose exec postgres psql`, versiones de k6, Java y PostgreSQL, sistema, CPU, memoria y límites de CPU de los contenedores.
    - Si falta `dataset_info`, lanza un error.
  - `scripts/performance/kit/meta.test.mjs`.
- Test que lo demuestra: `meta.test.mjs`:
  - `buildMeta` con datos de ejemplo tiene todos los campos de la decisión 8;
  - sin `dataset_info` lanza un error;
  - las fechas van en UTC;
  - no hay ningún campo con el token ni con la contraseña.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 7. `run.sh`: restauración, reposo y resultados (criterios 7 y 8)

- Ficheros:
  - `scripts/performance/run.sh <experimento> [repeticiones=3] [--condition base|sin-histogramas] [--size 10000] [--only <operación>]`. Comprueba antes de empezar que Prometheus responde (`127.0.0.1:9090`). En cada repetición:
    1. `docker compose stop backend`;
    2. `node scripts/volume-data/volume.mjs restore <size>`;
    3. `BACKEND_DB_NAME=urbanpulse_bench` más el entorno de la condición, y `docker compose up -d backend`;
    4. espera a que `GET /api/v1/categories` responda 200;
    5. `node scripts/performance/kit/meta.mjs` escribe `meta.json`;
    6. por cada operación de la condición: espera al reposo y ejecuta `docker compose --profile loadtest run --rm k6 run --out experimental-prometheus-rw --out json=/results/…/samples.json.gz …`.

    Cualquier fallo, o no llegar al reposo en el tiempo máximo (5 min por defecto), para con un código distinto de 0 y el motivo.
  - `scripts/performance/kit/idle.mjs`: espera al reposo preguntando a la API de Prometheus. Reposo = `sum(sli_outbox_pending) == 0` y ninguna petición en curso, con el *gauge* de peticiones activas de Micrometer sin contar la de Prometheus. La función que decide si hay reposo a partir de una respuesta de Prometheus es pura y lleva test.
  - `scripts/performance/kit/idle.test.mjs`.
  - La condición `sin-histogramas`: `SPRING_APPLICATION_JSON` con `management.metrics.distribution.percentiles-histogram` a `false` para `http.server.requests` y `hikaricp.connections.acquire`.
- Test que lo demuestra:
  - `idle.test.mjs`: con pendientes, con peticiones en curso, sin datos ("no verificable", no reposo) y en reposo;
  - `bash -n` sin errores;
  - ensayo manual de los cuatro fallos del criterio 8: Prometheus parado, plantilla sin verificar, backend que no arranca y un tiempo máximo de reposo de 1 s con el *outbox* ocupado. Su salida va en la PR.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs' && bash -n scripts/performance/run.sh`
- [x] Hecho

### 8. Ventanas de 10 s (criterio 4)

- Ficheros:
  - `scripts/performance/kit/windows.mjs`: lee `samples.json.gz` (en *streaming*, línea a línea) y calcula, por `operation`, `phase` y ventana de 10 s:
    - las muestras y p50, p95 y p99, con interpolación lineal entre rangos, el estimador de k6;
    - las peticiones por segundo, la tasa de errores y `dropped_iterations`;
    - "no verificable" con menos de 100 muestras.

    Los campos son los de `block2/ANALYSIS.md`. Es también una línea de órdenes: `node windows.mjs <samples.json.gz>`.
  - `scripts/performance/kit/fixtures/`: unas muestras pequeñas de un humo real, sin tokens, con su `summary.json`.
  - `scripts/performance/kit/windows.test.mjs`.
- Test que lo demuestra: `windows.test.mjs`:
  - con muestras sintéticas conocidas, los percentiles exactos;
  - con la *fixture*, p50, p95 y p99 de toda la fase iguales a los de su `summary.json` (±1 ms);
  - la ventana con menos de 100 muestras sale "no verificable";
  - los campos que espera `block2/ANALYSIS.md`.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 9. Sin `url`, sin ids y sin tokens (criterio 3)

- Ficheros:
  - `scripts/performance/kit/privacy.mjs`: recorre `summary.json` y `samples.json.gz` y falla si alguna muestra lleva la etiqueta `url`, si `name` lleva un número de id, o si aparece algo con forma de JWT.
  - `scripts/performance/kit/privacy.test.mjs`.
- Test que lo demuestra: `privacy.test.mjs`:
  - la *fixture* del paso 8 pasa;
  - una copia con una etiqueta `url`, con un id en `name` o con un JWT falla.

  El job del CI del paso 10 lo ejecuta también sobre la salida real del humo.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 10. Informe de varias repeticiones (criterio 5)

- Ficheros:
  - `scripts/performance/kit/report.mjs`: `node report.mjs <carpeta de la condición>` lee los `summary.json` de cada repetición y escribe la tabla en Markdown por operación:
    - mediana, mínimo y máximo de p50, p95 y p99, las peticiones por segundo, los errores y los fallos funcionales;
    - el SLO y su veredicto por repetición;
    - "no verificable" si falta alguna repetición o no hay muestras.

    Con dos condiciones, añade la comparación de RQ-06: diferencia de p95 frente al rango entre repeticiones.
  - `scripts/performance/kit/report.test.mjs`.
- Test que lo demuestra: `report.test.mjs`:
  - tres resúmenes de prueba dan la mediana y el rango esperados;
  - una repetición que no cumple el SLO sale marcada;
  - si falta una repetición, "no verificable";
  - la comparación de RQ-06 dentro y fuera del rango.
- Verificar: `node --test 'scripts/performance/kit/**/*.test.mjs'`
- [x] Hecho

### 11. CI (criterios 2, 13 y 15)

- Ficheros: `.github/workflows/ci.yml`:
  - el job de los tests de Node ejecuta también `node --test '../scripts/performance/kit/**/*.test.mjs'`;
  - job nuevo `performance-smoke`:
    1. calcula los ficheros cambiados (`git diff --name-only` contra la base de la PR; en un *push* a `develop` o `main`, siempre). Si no toca `src/**`, `scripts/performance/**` ni `docker-compose.yml`, termina en verde sin ejecutar nada;
    2. si sí: PostgreSQL con Docker Compose y el backend con `java -jar` (empaquetado con Maven, que ya tiene caché en el runner; construir la imagen dentro de Docker descargaría todas las dependencias en cada ejecución), con un `JWT_SECRET` de usar y tirar; k6 corre en un contenedor con `--network host`;
    3. espera a que el backend responda;
    4. ejecuta las ocho operaciones de `exp1-baseline` con `MODE=smoke ACCOUNTS=dev` y `K6_OUT=` vacío (sin *remote write*);
    5. pasa `privacy.mjs` sobre la salida;
    6. falla si alguna operación tiene errores o fallos funcionales.
- Test que lo demuestra:
  - el job en verde en la PR;
  - para el criterio 2, `setup()` del humo pide una incidencia que no existe y comprueba que el 404 no cuenta en `http_req_failed` (con `operation=setup`);
  - en una rama de prueba, cambiar un *check* para que falle pone el job en rojo. Se deshace antes de abrir la PR.
- Verificar: el CI de la PR.
- [x] Hecho

### 12. Documentación y ensayo sobre `develop` (criterios 7 a 11 y 14)

Necesita la PR de José (cuentas generadas que pueden iniciar sesión) integrada en `develop`.

- Ficheros:
  - `scripts/performance/README.md`: la guía corta del kit, es decir, su "API" (contrato de la spec), etiquetas, fases, formato de resultados, cómo añadir un experimento y cómo encajan las ventanas con `block2`;
  - `docs/development.md`: cómo levantar el entorno para medir y usar `run.sh`;
  - `CHANGELOG.md`;
  - `docs/specs/search/009-capacidad-picos/spec.md`: nota de que el kit es de Nacho, con el permiso de Juanjo.
- Ensayo:
  - `run.sh exp1-baseline 1 --condition base` y `run.sh exp1-baseline 1 --condition sin-histogramas` sobre la plantilla de 10.000 regenerada;
  - `report.mjs` de las dos;
  - captura del panel "p95: cliente (k6) frente a servidor" de Grafana;
  - comprobación en Prometheus de que no hay series de k6 con la etiqueta `url`.
- Test que lo demuestra: la salida del ensayo, la tabla y la captura van en la PR. Son los criterios 7, 9, 10 y 11; el 8 ya se hizo en el paso 7.
- Verificar: `scripts/performance/run.sh exp1-baseline 1 && node scripts/performance/kit/report.mjs scripts/performance/results/exp1-baseline/base --repetitions 1`
- [x] Hecho, con dos pendientes:
  - **Ensayo (2026-12-09, commit 76eb5f8, plantilla de 10.000):** con `ACCOUNTS=dev`, porque la PR de José todavía no está en `develop`.
    - `base`: las ocho operaciones, 1.200 peticiones medidas cada una (240 en `validate_incident`), 0 errores HTTP, 0 fallos funcionales y todas dentro de su SLO.
    - `sin-histogramas`: `staff_inbox` y `create_incident`, con "Histogramas apagados, como pide la condición".
    - `privacy.mjs`: "Sin url, ids ni tokens en 20 ficheros".
    - Prometheus: 0 series de k6 con `url` o con ids en `name`; el p95 de k6 lleva las ocho operaciones más `setup`.
    - La salida, la tabla y las capturas van en la PR.
  - **Pendiente 1:** repetir el ensayo con `ACCOUNTS=volume` cuando entre la PR de José (criterio 10: una cuenta distinta por VU).
  - **Pendiente 2:** la nota en `search/009` espera al permiso de Juanjo.

### 13. PR 2: medición oficial sobre la `v0.2.0` (criterio 12)

Después de congelar la `v0.2.0` (#234).

- Ficheros:
  - `docs/specs/shared/002-kit-k6-y-linea-base/resultados/`: `base.md` y `sin-histogramas.md`, generados con `report.mjs`, con el `meta.json` de cada repetición resumido;
  - DD-007, sección 12, "SLI y SLO tras la línea base": por cada SLO, el valor propuesto, el resultado de las tres repeticiones y si se confirma o se corrige, y lo que no se pudo verificar;
  - si se corrige algún SLO: la tabla 7.2 del DD-007 y `kit/slo.mjs` (con su `SLO_VERSION`);
  - la spec a `estado: implementada`.
- Test que lo demuestra: `run.sh exp1-baseline 3 --condition base` y `run.sh exp1-baseline 3 --condition sin-histogramas` sobre la etiqueta `v0.2.0`, en una sola máquina, con los límites de CPU anotados en `meta.json`.
- Verificar: la tabla y su `meta.json` dicen `v0.2.0` y la misma huella del conjunto de datos en las seis repeticiones.
- [ ] Hecho

## Verificación final

- [x] `node --test 'scripts/performance/kit/**/*.test.mjs'` en verde: 56 tests, 56 en verde y 0 fallos
- [x] `./mvnw -B verify` en verde (no cambia el backend, pero sí `docker-compose.yml`): `Tests run: 2141, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [ ] El job `performance-smoke` en verde en la PR
- [x] Cada criterio de aceptación tiene su test (el 10, con cuentas `volume`, cuando entre la PR de José; el 12, en la PR 2):
  - Criterio 1 → `slo.test.mjs`
  - Criterio 2 → humo del CI (404 en `setup()`)
  - Criterio 3 → `privacy.test.mjs` y `privacy.mjs` en el CI
  - Criterio 4 → `windows.test.mjs`
  - Criterio 5 → `report.test.mjs`
  - Criterio 6 → `meta.test.mjs`
  - Criterios 7 y 8 → ensayo de `run.sh` (paso 7 y paso 12), con su salida en la PR
  - Criterio 9 → captura de Grafana y consulta a Prometheus (paso 12)
  - Criterios 10 y 11 → ensayo sobre `develop` (paso 12)
  - Criterio 12 → PR 2 (paso 13)
  - Criterio 13 → job `performance-smoke`
  - Criterio 14 → `scripts/performance/README.md` y `docs/development.md`
  - Criterio 15 → tests del kit en el CI
- [x] `docs/api/openapi.json`: no cambia
- [x] `workspace.dsl` y ADR: no cambian (el kit ya está en ADR-0027)

## ¿Qué haría fallar esto?

- **k6 no importa `.mjs`** → se ve en el paso 1; se pasa a `.js` con `"type": "module"`.
- **`systemTags` sin `url` rompe algo de k6 o del *remote write*** → se ve en el humo del paso 5 y en Grafana. Plan B: dejar `url` y sobrescribirla con la plantilla en cada petición (`tags: { url: name }`).
- **`restore` corta conexiones mientras el backend arranca** → `run.sh` para el backend antes de restaurar. Se ve en el ensayo.
- **El reposo no llega nunca** (por ejemplo, un *listener* con publicaciones atascadas) → el tiempo máximo y el mensaje con el `listener` que no baja; se ensaya en el paso 7.
- **Faltan incidencias en `REPORTED`** → `exec.test.abort()` con un mensaje; con 500 y *pacing* de 5 s sobran unas 200.
- **La plantilla no tiene las cuentas de la decisión 12** (anterior a la PR de José) → `loginAll` falla en `setup()` con el mensaje "regenera la plantilla con la versión 2 de `volume-data`".
- **El humo del CI tarda demasiado o es inestable** → se acota con `timeout-minutes: 20` (empaquetar el backend con Maven, arrancarlo y las ocho operaciones). Si falla por la descarga de imágenes, es un problema de la infraestructura, no del kit, y se vuelve a lanzar una vez.
- **k6 y el backend en la misma máquina se quitan CPU** (riesgo R-1) → se anotan los límites en `meta.json` y en el informe; si hace falta, `cpus` en el servicio `k6`.

## Riesgos y notas

- El paso 12 depende de la PR de José. Si tarda, la PR 1 puede abrirse con los pasos 1 a 11 y el ensayo con las cuentas `dev` (`ACCOUNTS=dev`, sin repartir la carga), y repetir el ensayo con `volume` cuando entre la de José.
- `windows.mjs` lee el fichero en *streaming*: 10 VUs a 1 petición por segundo durante 2,5 min son unas 1.500 muestras por operación, pero los experimentos 2 y 3 generan muchas más.
- Toca `docker-compose.yml` y `ci.yml`, que son de P1 (míos). No toca código de otros bloques. La nota en `search/009` es de Juanjo y va con su permiso.
- Tiempo de medición de la PR 2: unos 70 minutos (`base`) más 17 (`sin-histogramas`), más las esperas al reposo.
