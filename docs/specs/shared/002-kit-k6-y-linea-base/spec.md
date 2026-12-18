---
estado: aprobada        # borrador | aprobada | implementada
modulo: shared          # transversal: pruebas de carga (ADR-0027, DD-007)
rf: []                  # no implementa RF: mide los atributos de calidad (RQ-04 a RQ-06 del DD-007)
autor: Nacho
fecha: 2026-12-08
---

# 002 · Kit común de k6 y línea base de las operaciones

Issue: #237 · Diseño: [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md) (6.3, 6.4, 7.2, 7.3 y pasos 5 y 6 del plan) · ADR: [0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md) · Parte de: spec [`shared/001`](../001-observabilidad/spec.md) (entorno de observabilidad, implementada) · Reparto: Q2 y Q3 (etapa 3)

## Objetivo

Dar a los cinco un **kit común de k6** con el que cada experimento de la etapa 3 se ejecute igual: inicio de sesión, etiquetas, fases, umbrales sacados de los SLO, resultados con su `meta.json`, restauración de la base de referencia y espera al reposo antes de cada repetición. Y con ese kit, medir el **experimento 1**: la línea base de cada operación, que confirma o corrige los SLO propuestos del DD-007 (7.2).

Hoy solo existe la prueba de humo de la spec `shared/001` (`scripts/performance/smoke/smoke.js`), que no es el kit, y las utilidades de análisis de Juanjo (`scripts/performance/block2/`), que no ejecutan carga y esperan el contrato del kit (specs `search/009` y `search/010`). Los experimentos 2, 3 y 4 (#238, #239 y #195) están bloqueados por esta spec.

## Origen

- **[Temario]** Percentiles p50, p95 y p99, nunca la media; tres repeticiones por condición con su variabilidad; modelos abierto y cerrado de carga, y `dropped_iterations` en el abierto; calentamiento separado de la medida.
- **[DD-007]** Las operaciones, los SLI y SLO de 7.2, el contrato del kit (6.4 y "Contrato del kit", Q2), la base de referencia de 10.000 incidencias (7.3) y el plan (pasos 5 y 6). El DD está validado por el profesor (1 de diciembre).
- **[ADR-0027]** `grafana/k6` con versión fija en el perfil `loadtest`, *remote write* a Prometheus más resumen JSON y muestras en bruto, el kit en `scripts/performance/`.
- **[Specs de los demás]** Lo que esperan del kit: `search/009` y `search/010` (Juanjo, etiquetas, *pacing*, ventanas y manifiesto) e `incidents/010` (José, `restore` y `dataset_info`).

## Alcance

- Incluye:
  - `scripts/performance/kit/`: lo común, en módulos de k6 (configuración por variables de entorno, inicio de sesión, operaciones con sus *checks*, etiquetas, fases, umbrales a partir de la tabla de SLO, `handleSummary`) y utilidades de Node (`meta.json`, ventanas de 10 s a partir de las muestras en bruto, informe de varias repeticiones), con sus tests `node:test`.
  - `scripts/performance/run.sh <experimento> [repeticiones=3]`: la ejecución de una condición con su restauración, su reposo y sus resultados.
  - `scripts/performance/exp1-baseline/`: el experimento 1.
  - Una prueba de humo del kit en el CI, contra el backend del job (DD-007, paso 5).
  - Los cambios mínimos de Docker Compose para que k6 escriba sus resultados y el backend mida contra la base de referencia, y `scripts/performance/results/` en `.gitignore`.
  - La medición oficial del experimento 1 sobre la etiqueta `v0.2.0` y su tabla, en una segunda PR (ver "Entrega en dos PR").
- Fuera de alcance:
  - Los escenarios de los experimentos 2, 3 y 4: son de Juanjo, Javi, José y Fernando. El kit les da lo común y el formato de resultados.
  - Cambiar `scripts/performance/block2/` o `scripts/volume-data/`: se usan tal como están.
  - Cambiar los SLO del DD-007 antes de medir. Si la línea base pide corregir alguno, se corrige en el DD-007 en la PR de resultados.
  - El informe común de la práctica (Q8, #240).
  - Medir en AWS.

## Decisiones de diseño

1. **Estructura.** `kit/` (lo común), una carpeta por experimento (`exp1-baseline/`, y las que añadan los demás) y `results/` ignorada por git. Los experimentos importan el kit por ruta relativa. El kit tiene versión (`KIT_VERSION`), que va en cada `meta.json`. **[DD-007]**
2. **Operaciones y etiquetas.** Los nombres oficiales de la etiqueta `operation` son los del DD-007: `login`, `my_incidents`, `incident_detail`, `notifications`, `staff_inbox`, `incident_map`, `create_incident` y `validate_incident`. Lo que no se mide lleva `operation=setup`. Cada escenario lleva además `experiment`, `phase`, `condition` y `repetition`. Cada petición lleva `name` con la ruta como plantilla (`/api/v1/incidents/{id}`) y el kit quita la etiqueta de sistema `url`, para no mandar ids a Prometheus (riesgo R-3, cardinalidad). Los nombres internos de Juanjo (`create`, `map`) se traducen a los oficiales en su adaptador, como ya dice `block2/ANALYSIS.md`. **[DD-007; search/010]**
3. **Errores y fallos funcionales.** El kit declara en el contexto de inicio `http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }))`: solo los 5xx y los errores de red cuentan en `http_req_failed` (`sli_error_rate`). Cada operación declara sus respuestas esperadas con *checks* propios (por ejemplo, `create_incident` espera 201 y `Location`); un 4xx inesperado es un fallo funcional, no un error. **[DD-007, 7.2]**
4. **Inicio de sesión fuera de lo medido.** `setup()` inicia sesión una vez por prueba con cada cuenta, con `operation=setup`, y cada VU toma su token por `__VU`. Nunca se escribe un token en el resumen ni en el log (`handleSummary` quita `setup_data`, que los lleva). Los tokens duran 1 h y el kit todavía no los renueva: `buildOptions` rechaza una ejecución de más de 50 minutos con un mensaje que lo explica. El experimento 1 dura 2,5 min por ejecución. Si otro experimento necesita más, se añade la renovación al kit, con `operation=setup` y fuera de la fase de medida. `login` solo se mide como operación propia. **[DD-007; revisión del `spec-verifier`]**
5. **Fases como escenarios.** Cada operación tiene un escenario de calentamiento (`phase=warmup`, 30 s) y otro de medida (`phase=measure`) que empieza cuando acaba el primero. Los umbrales y el resumen se calculan sobre submétricas de la fase de medida (`http_req_duration{operation:…,phase:measure}`), con `summaryTrendStats` = `med`, `p(95)`, `p(99)`, `avg`, `min`, `max` y `count`. Los umbrales nunca abortan la prueba. **[DD-007]**
6. **Umbrales a partir de una tabla.** `kit/slo.mjs` copia la tabla de 7.2 del DD-007 con su versión (`SLO_VERSION`, la fecha de la última revisión del DD), y el kit genera los umbrales de cada operación: latencia por percentil según su grupo (lecturas, mapa, escrituras o inicio de sesión), `http_req_failed` y `checks`. En la línea base, errores y fallos funcionales = 0. **[DD-007, 7.2]**
7. **Salidas.** `run.sh` pasa a k6 las dos salidas de forma explícita: `--out experimental-prometheus-rw` (la evolución en Grafana) y `--out json=<carpeta>/samples.json.gz` (las muestras en bruto, comprimidas). Además, `handleSummary` escribe `summary.json`, que **es la fuente de los percentiles que se informan**. Pasar `--out` sustituye a `K6_OUT`, así que se ponen las dos. Si el *remote write* falla, la medida sigue y las ventanas salen de las muestras en bruto (riesgo H-3). **[DD-007; ADR-0027]**
8. **Resultados.** `scripts/performance/results/<experimento>/<condición>/<UTC>-r<n>/`, con una subcarpeta por operación cuando el experimento las ejecuta por separado. `meta.json` lleva:
   - el commit y la etiqueta, y si había cambios sin subir;
   - el conjunto de datos (tamaño, plantilla, huella SHA-256 y `verified_at` de `dataset_info`);
   - las versiones del kit, de k6, de Java y de PostgreSQL;
   - la máquina (sistema, CPU, memoria) y los límites de CPU de los contenedores, también el de k6 (de la configuración de Compose);
   - los parámetros, el conjunto de cuentas (`volume` o `dev`) y los perfiles del backend;
   - `SLO_VERSION`, el número de repetición, un `runId`, y el inicio y el fin en UTC.

   Es el manifiesto que pide `search/009`. k6 escribe en un volumen nuevo de lectura y escritura (`./scripts/performance/results:/results`); el de los scripts sigue de solo lectura. **[DD-007; search/009]**
9. **Restauración y reposo antes de cada repetición.** `run.sh`:
   1. para el backend;
   2. restaura la base de referencia con `node scripts/volume-data/volume.mjs restore <N>` (10.000 por defecto, ~0,5 s), que se niega si la plantilla no está verificada;
   3. arranca el backend contra la base de mediciones (`urbanpulse_bench`) y espera a que responda;
   4. espera al reposo: `sli_outbox_pending` = 0 en todos los `listener` y ninguna petición en curso en el servidor, preguntando a Prometheus, con dos lecturas seguidas tomadas al menos 15 s después de empezar a esperar (Prometheus y el *gauge* del *outbox* se refrescan cada 15 s). Si no existe la serie de peticiones en curso, no hay reposo ("no verificable"). En la primera espera de cada repetición comprueba además que el backend publica (`base`) o no (`sin-histogramas`) los histogramas, para que la condición no se ignore sin aviso.

   Un error HTTP en la preparación (`setup()`) invalida la repetición.

   Si no puede comprobar la restauración o el reposo en el tiempo máximo, no arranca la repetición y lo dice. Por eso `run.sh` necesita los perfiles `app` y `observability`. Arrancar el backend en cada repetición deja cada una con una JVM limpia; el calentamiento de 30 s cubre la compilación JIT. Para que el backend de Compose apunte a la base de mediciones sin tocar la de PostgreSQL ni la de desarrollo, su `DB_URL` pasa a usar `${BACKEND_DB_NAME:-${DB_NAME:-urbanpulse}}`. **[DD-007; incidents/010]**
10. **Ventanas de 10 s.** `kit/windows.mjs` lee `samples.json.gz` y calcula, por serie (escenario con su operación, fase y nivel de carga: dos niveles nunca se mezclan) y ventana de 10 s: número de muestras, p50, p95 y p99 (con interpolación lineal entre rangos, el mismo estimador que k6), peticiones por segundo, tasa de errores y `dropped_iterations`. Marca como "no verificable" la ventana con menos de 100 muestras, y como incompleta la que dura menos de 10 s. Los descartes se conservan aunque la serie no tenga respuestas o caigan fuera del rango de las duraciones (revisión de Juanjo en #338). Su salida tiene los campos que consume el adaptador de Juanjo (`block2/ANALYSIS.md`: `operation`, `load`, `startMs`/`endMs` en UTC y `metrics{samples, p50Ms, p95Ms, p99Ms, throughputRps, errorRate, droppedIterations}`). Prometheus lee cada 15 s, así que las ventanas nunca se interpolan desde Prometheus. **[DD-007; search/010; #238]**
11. **Experimento 1: modelo de carga.** Cada operación se mide por separado, en su propia ejecución de k6. El modelo es cerrado (`constant-vus`), con 10 VUs y *pacing* de 1 s por iteración: cada VU espera lo que falte hasta 1 s, unas 10 peticiones por segundo. Calentamiento de 30 s y medida de 2 min. Antes de cada operación, `run.sh` espera al reposo. Primero van las lecturas y al final las escrituras, para que lo que escriben no cambie lo que miden las demás. Una repetición dura unos 22 minutos. **[DD-007, paso 6; search/009, *pacing* explícito; confirmado por Nacho el 2026-12-08]**
12. **Experimento 1: cuentas y datos.** Sobre la base de referencia de 10.000 incidencias. Hoy solo pueden iniciar sesión las cuentas del perfil `dev`: los usuarios de la carga por SQL no tienen contraseña (spec `incidents/010`, decisión 10). Por eso **José cambia su carga**: los 50 primeros ciudadanos generados y todo el personal generado (10 operadores y 30 técnicos) reciben la contraseña del perfil `dev` (`urbanpulse-dev`). Es la misma contraseña, que ya es pública, y el SQL copia el hash de la cuenta `ciudadano@urbanpulse.dev`, así que no entra ningún secreto nuevo ni ningún hash escrito en el SQL. Con eso, cada VU entra con su propia cuenta según `__VU`:
    - los ciudadanos generados del 1 al 10, cada uno con sus incidencias de la carga (unas 10 de media), para `my_incidents`, `notifications`, `incident_detail` (sus incidencias) y `create_incident`;
    - los operadores generados del 1 al 10, para `staff_inbox`, `incident_map` y `validate_incident`.

    Si la plantilla no tiene esas cuentas (una generada antes del cambio), `setup()` falla al iniciar sesión y la repetición no se mide. Los técnicos y el resto de ciudadanos con contraseña son para los demás experimentos.

    `validate_incident` gasta una incidencia en `REPORTED` en cada llamada (unas 500 en la base de 10.000). Por eso usa un *pacing* de 5 s, unas 2 por segundo y 300 en la medida. `setup()` reparte los ids en `REPORTED` por índice global de iteración, y la prueba se detiene si se acaban. El mapa usa una caja fija de 0,5° por eje centrada en Málaga (36,7213, −4,4214) y `limit=500`. Las altas se reparten por 10.000 posiciones distintas, separadas unos 90 m, sin repetirse entre calentamiento y medida, para no amontonar trabajo de la detección de duplicados en segundo plano. **[DD-007; incidents/010; código]**
13. **Experimento 1: condiciones (RQ-06).** La condición `base` (perfiles `dev,perf`, histogramas activos, sin `show-sql`) mide las ocho operaciones: es la línea base. Para RQ-06, la condición `sin-histogramas` mide solo `staff_inbox` y `create_incident` (una lectura y una escritura) con `SPRING_APPLICATION_JSON` que desactiva `percentiles-histogram` y todo lo demás igual. Se acepta H-2 si la diferencia de p95 con `base` queda dentro del rango entre repeticiones; si no, los histogramas se apagan y los percentiles salen solo de k6. `show-sql` no se compara: el perfil `perf` lo apaga siempre y nunca se mide con él. Con tres repeticiones, `base` dura unos 70 minutos y `sin-histogramas`, unos 17. **[DD-007, RQ-06 y H-2; decidido por Nacho el 2026-12-08]**
14. **Informe.** `kit/report.mjs` junta las repeticiones de una condición y escribe una tabla en Markdown por operación:
    - p50, p95 y p99 (la mediana de las tres repeticiones, con el mínimo y el máximo), peticiones por segundo, errores y fallos funcionales;
    - el SLO propuesto y si se cumple en cada repetición;
    - "no verificable" cuando no hay muestras suficientes, cuando falta la métrica de errores, la de *checks* o sus umbrales, o cuando las repeticiones no se pueden juntar: números de repetición repetidos, o distinto código, datos, cuentas, parámetros, configuración del backend, versión del kit o de los SLO, o máquina (revisión de Juanjo en #338).

    En el experimento 1, `dropped_iterations` siempre es 0 porque el modelo es cerrado. La tabla se sube a `docs/informe-calidad/resultados/` (informe común, #240); las muestras no se suben. **[DD-007; comentario de Fernando en #237]**
15. **Humo en el CI.** Un job nuevo, `performance-smoke`, arranca PostgreSQL con Docker Compose y el backend con `java -jar` (perfil `dev`; así aprovecha la caché de Maven del runner en vez de descargar las dependencias dentro de Docker), y ejecuta `exp1-baseline` en modo humo: 1 VU, 10 s por operación, sin *remote write*, sin restaurar y con los umbrales informativos. Falla si alguna operación tiene un error o un fallo funcional. Así un cambio de la API que rompa el kit se ve en la PR que lo rompe. Solo se ejecuta cuando la PR toca `src/**`, `pom.xml`, `scripts/performance/**` o `docker-compose.yml`, porque añade unos 4 minutos (`pom.xml` cambia el backend tanto como `src/**`). **[DD-007, paso 5; decidido por Nacho el 2026-12-08]**
16. **Entrega en dos PR.** La primera trae el kit, `run.sh`, `exp1-baseline`, los cambios de Compose, el humo en el CI y un ensayo completo sobre `develop` (una repetición de la condición `base`), con `Refs #237`. Con ella se desbloquean los experimentos 2, 3 y 4. La segunda, después de congelar la `v0.2.0` (#234), trae la medición oficial (tres repeticiones de cada una de las dos condiciones), sus tablas y, si hace falta, la corrección de los SLO en el DD-007, con `Closes #237`. **[reparto, sección 4: la línea base se mide sobre la etiqueta de la etapa 2]**

## Criterios de aceptación

### Kit (`scripts/performance/kit/`)

1. Dado `kit/slo.mjs`, cuando el kit genera los umbrales de una operación, entonces cada una tiene los de su grupo de 7.2 del DD-007 sobre la submétrica de su fase de medida (por ejemplo, `http_req_duration{operation:incident_map,phase:measure}` con `p(50)<300`, `p(95)<800` y `p(99)<1500`), más `http_req_failed` y `checks` de esa operación. Ninguno aborta la prueba. *Test `node:test`.*
2. Dado una respuesta 4xx, entonces no cuenta en `http_req_failed`; dado un 5xx o un error de red, sí. Dado una respuesta distinta de la que la operación espera, entonces falla su *check* (fallo funcional). *Test de humo del CI, con una operación que provoca un 404 a propósito.*
3. Dado una ejecución, entonces ninguna muestra de Prometheus ni de `samples.json.gz` lleva la etiqueta `url`, y `name` es la plantilla de la ruta, sin ids. Ningún token aparece en `summary.json`, `samples.json.gz` ni el log de k6. *Test `node:test` sobre la salida del humo.*
4. Dado `kit/windows.mjs` y unas muestras conocidas (fichero de prueba), entonces calcula por operación, fase y ventana de 10 s las muestras, p50, p95 y p99 (iguales a las de k6 para las mismas muestras, ±1 ms), las peticiones por segundo, la tasa de errores y `dropped_iterations`, con los campos que espera `block2/ANALYSIS.md`; y marca "no verificable" la ventana con menos de 100 muestras. *Test `node:test`.*
5. Dado `kit/report.mjs` y los resúmenes de tres repeticiones de prueba, entonces escribe por operación la mediana, el mínimo y el máximo de p50, p95 y p99, las peticiones por segundo, los errores, los fallos funcionales y el veredicto del SLO por repetición, y "no verificable" si falta alguna repetición o no hay muestras. *Test `node:test`.*
6. Dado `kit/meta.mjs`, entonces `meta.json` tiene todos los campos de la decisión 8. Si no puede leer `dataset_info`, la repetición no arranca. *Test `node:test`.*

### Ejecución (`run.sh`)

7. Dado `run.sh exp1-baseline 3`, cuando se ejecuta con los perfiles `app` y `observability` levantados, entonces antes de cada repetición restaura la base, arranca el backend contra `urbanpulse_bench` y espera al reposo, y deja en `results/exp1-baseline/base/<UTC>-r<n>/` el `meta.json` y, por operación, `summary.json` y `samples.json.gz`. *Ensayo manual, con su salida en la PR.*
8. Dado que falta Prometheus, la plantilla no está verificada, el backend no arranca o no se alcanza el reposo en el tiempo máximo, entonces `run.sh` no ejecuta la repetición, dice por qué y termina con un código distinto de 0. *Ensayo manual de cada caso.*
9. Dado una ejecución, entonces el panel "p95: cliente (k6) frente a servidor" de Grafana muestra cada operación por su `operation`, y k6 no envía series con ids. *Comprobación manual en Grafana, con captura en la PR.*

### Experimento 1

10. Dado la condición `base` y una plantilla con las cuentas de la decisión 12, entonces se miden las ocho operaciones con el modelo, las cuentas y los datos de las decisiones 11 y 12, y cada VU usa una cuenta distinta. Con una plantilla sin esas cuentas, la repetición no arranca y lo dice. Ninguna repetición se queda sin incidencias en `REPORTED` para `validate_incident`. *Ensayo sobre `develop` en la primera PR.*
11. Dado la condición `sin-histogramas`, entonces se miden `staff_inbox` y `create_incident` con el backend configurado como dice la decisión 13, y `meta.json` registra la condición y su configuración. *Ensayo de una repetición en la primera PR.*
12. Dado la `v0.2.0` congelada, cuando se ejecutan tres repeticiones de cada condición, entonces `docs/informe-calidad/resultados/` tiene la tabla de cada condición. El DD-007 dice, por cada SLO, el valor propuesto, el resultado de las tres repeticiones y si queda validado o corregido, y señala lo que no se pudo verificar (comentario de Fernando en #237). *Segunda PR.*

### CI y documentación

13. Dado una PR que toca `src/**`, `pom.xml`, `scripts/performance/**` o `docker-compose.yml`, entonces el job `performance-smoke` ejecuta el humo del kit contra el backend del job y falla si alguna operación tiene errores o fallos funcionales. *CI.*
14. Dado `docs/development.md`, entonces explica cómo levantar el entorno para medir, cómo usar `run.sh`, cómo añadir un experimento con el kit y dónde quedan los resultados. `scripts/performance/README.md` es la guía corta del kit, con sus etiquetas, fases y formato de resultados para los demás experimentos.
15. Los tests del kit (`node --test 'scripts/performance/kit/**/*.test.mjs'`) corren en el CI, como los de `block2`.

## Contrato

No cambia la API. Lo que el kit expone a los demás experimentos (la "API" del kit, documentada en `scripts/performance/README.md`):

```js
// kit/config.js: config = { baseUrl, experiment, condition, repetition, mode ('measure' | 'smoke'), accounts, resultsDir }
// kit/accounts.mjs (puro)
export function accountSet(name, counts)      // 'volume' | 'dev' → { citizen: [{ email, password }], operator: [...] }
export function accountFor(list, vu)          // lo que le toca a un VU
// kit/auth.js
export function loginAll(set)                 // en setup(): { citizen: [tokens], operator: [tokens] }; falla si alguna no entra
export function tokenFor(tokens, role)        // en la VU: el token que le toca por __VU
// kit/operations.js: una función por operación del DD-007, con sus etiquetas y sus checks
export function staffInbox(token, params)     // operation=staff_inbox
export function createIncident(token, body)   // operation=create_incident
// … login, myIncidents, incidentDetail, notifications, incidentMap, validateIncident; collectIds y activeCategoryIds
// kit/scenarios.mjs (puro)
export function phased(operation, { vus, warmup = '30s', measure = '2m', exec, tags })  // dos escenarios constant-vus
export function buildOptions({ scenarios, operations, baseline })   // umbrales, summaryTrendStats, systemTags sin url
// kit/slo.mjs (puro)
export function thresholdsFor(operations, { baseline })
// kit/pacing.js
export function paced(seconds, fn)
// kit/summary.js
export function handleSummaryTo(dir)          // summary.json, sin setup_data (tokens)
```

`phased` solo crea escenarios `constant-vus`, que es lo que usa el experimento 1. Un experimento con otro ejecutor (`ramping-arrival-rate`, por ejemplo) construye sus escenarios con las mismas etiquetas y los pasa a `buildOptions`. `run.sh` ejecuta un k6 por operación de la condición, con `OPERATION`; un experimento que mezcla operaciones en una sola ejecución declara una única entrada en su `operations.json`.

## Datos

No hay migraciones. Se usa la plantilla `urbanpulse_ref_10000` de `scripts/volume-data` (José), restaurada en `urbanpulse_bench`, con los usuarios generados que pueden iniciar sesión (decisión 12). El cambio de la carga es de José, en su propia PR, y la primera PR del kit depende de él para el ensayo.

## Impacto en otros módulos

- **Ningún módulo del backend.** Solo se lee la API.
- **`docker-compose.yml` (P1, Nacho):** el volumen de resultados de k6 y `BACKEND_DB_NAME` en el `DB_URL` del backend. El resto de servicios no cambia.
- **`.github/workflows/ci.yml` (P1, Nacho):** el job `performance-smoke` y los tests del kit.
- **`scripts/performance/smoke/smoke.js` (spec `shared/001`):** se queda como está, salvo un arreglo de una línea. `setResponseCallback` se llama hoy dentro de `setup()`, así que solo vale para esa función, y pasa al contexto de inicio.
- **Juanjo (`block2`, #238):** su adaptador traduce `create`/`map` a `create_incident`/`incident_map` y lee las ventanas de `kit/windows.mjs`. Se le pide que revise las decisiones 2, 8 y 10. Las specs `search/009` y el README de `block2` dicen que el kit es de Fernando; el reparto, el DD-007 y la #237 dicen que es de Nacho. Se anota en `search/009` con su permiso.
- **José (`volume-data`, #195):** se usan `restore` y `dataset_info` tal como están. Se le pide un cambio en su carga (decisión 12): contraseña del perfil `dev` para los 50 primeros ciudadanos y todo el personal generado, copiando el hash de la cuenta `dev`, con la decisión 10 de `incidents/010` actualizada. Lo hace él en su PR. Su experimento 4 reutiliza `run.sh` con `--size`.
- **Javi (#239):** reutiliza las fases y el formato de resultados.

## Supuestos

- `[CONFIRMADO]` Operaciones, SLO, fases de 30 s, 10 VUs y 2 min por operación, tres repeticiones, estructura de carpetas y salidas (DD-007, validado el 1 de diciembre; ADR-0027 aceptado).
- `[CONFIRMADO]` El kit es de Nacho (reparto, Q2; DD-007; #237).
- `[CONFIRMADO]` `restore 10000` tarda unos 0,5 s y cierra las conexiones abiertas (`scripts/volume-data/README.md`).
- `[CONFIRMADO]` Solo el ciudadano crea incidencias (spec `incidents/017`, #333) y solo `OPERATOR` y `ADMIN` ven el mapa (spec `search/008`).
- `[CONFIRMADO]` Cada operación se mide por separado, en modelo cerrado con 10 VUs y *pacing* de 1 s; la mezcla de operaciones es cosa del experimento 2 (Nacho, 2026-12-08).
- `[CONFIRMADO]` El humo del CI solo corre cuando cambian `src/**`, `scripts/performance/**` o `docker-compose.yml` (Nacho, 2026-12-08).
- `[CONFIRMADO]` José da la contraseña del perfil `dev` a los 50 primeros ciudadanos y a todo el personal generado de su carga (Nacho, 2026-12-08; pendiente de que José lo haga).
- `[INFERIDO]` `validate_incident` con *pacing* de 5 s mide su latencia igual de bien. El SLO es de latencia, no de rendimiento.
- `[CONFIRMADO]` RQ-06 compara solo los histogramas, con `staff_inbox` y `create_incident`; `show-sql` no se compara (Nacho, 2026-12-08; DD-007 actualizado).

## Preguntas abiertas

Ninguna. Las cuentas de prueba y RQ-06 están en las decisiones 12 y 13.
