# Exp2 · referencia v0.2.1 · Windows / Git Bash

**30/12: campaña autorizada por Nacho y Juanjo, sin repetir la cualificación.**
Se conserva el [intento fallido](qualification-20261230.md) como preliminar.
[Decisión de Nacho](https://github.com/josejavigb/urbanpulse-/pull/370#issuecomment-8225540877):
mantener aplicación, Hikari, cuotas, perfiles y maxVUs; incluir los descartes y
el agotamiento de VUs como evidencia de saturación del sistema bajo ese presupuesto.
No equivale a demostrar capacidad máxima ni a atribuir todos los descartes al servidor.
Los 100 VUs censuran la carga ofrecida; CPU/RAM libres de k6 no eliminan esa limitación.
No se han ejecutado mediciones oficiales todavía.

Refs #238/#370. Hotfix autorizada por Juanjo tras la
[revisión de Nacho](https://github.com/josejavigb/urbanpulse-/pull/370#pullrequestreview-6532092180).
**Referencia definitiva:** v0.2.1, SHA
`9934ae72f2fc80cbfef73350340662218c8049c3`, kit1.1.0, CI verde.
#373/#414/#426 integradas; Nacho confirma perfiles y presupuesto.
**Continuar con las 33 ejecuciones, previa comprobación de identidad y host.**
La puerta es ahora la aceptación explícita del protocolo con censura, no convertir
la cualificación fallida en aprobada. Conservar su resultado y los seis pilotos.
No crear/mover
etiquetas ni fusionar desde estos comandos. v0.2.0 y sus seis pilotos quedan intactos.

## Cambio y matriz confirmada por Nacho

KIT_VERSION pasa de1.0.0 a1.1.0: solo cambia cómo Exp2 reparte diez cuentas de
mapa entre más VUs y lo registra. Se conservan autenticación, SLO2026-12-08,
runner/restauración, operaciones y análisis comunes. Coordinar con las otras
hotfix de scripts el kit final y comprobarlo en el tag conjunto, sin mezclar
versiones silenciosamente. La aplicación continúa siendo la de v0.2.0,
HS256, datasetv2/N10000/semilla42/fecha2026-11-01. No copiar nada de develop/v3.

El kit conjunto incluye también cambios de los otros experimentos, declarados
en sus PR. El verificador permite los helpers EXPLAIN conocidos de Exp4 y su
documentación/tests; sigue rechazando cambios en generate/restore/verify, SQL
del dataset o archivos nuevos no previstos. Las variantes de operaciones de
Exp4 no cambian los SLO de incident_map/create_incident. No confundir igualdad
de la aplicación con igualdad binaria de todo el kit entre ambas etiquetas.

| Perfil | Carga | VUs/cuentas | Horizonte por repetición |
|---|---|---|---:|
| create-closed | 10/25/50 VUs, pacing1s | máximo50/50 distintas |470s|
| create-fixed, create-fixed-20, create-fixed-40 |10/20/40iteraciones/s, separados|50/50 distintas|160s cada uno|
| create-ramping |10/20/40iteraciones/s|50/50 distintas|470s|
| map-closed |10/25/50/100 VUs, pacing1s|máximo100/10 compartidas|615s|
| map-fixed-40, -80, -160, -320 |40/80/160/320iteraciones/s, separados|preasignados50/máximo100,10cuentas|160s cada uno|
| map-ramping |40/80/160/320iteraciones/s|preasignados50/máximo100,10cuentas|615s|

Altas, tasas abiertas40/80/160/320,50/100VUs del mapa y niveles cerrados
10/25/50/100 están confirmados por Nacho en su aprobación de #414, ahora
posibles sin exigir100operadores. No son capacidad demostrada: el presupuesto del generador
se registra como límite experimental. Son11configuraciones ×3repeticiones =33ejecuciones,
9870s =164,5min de horizontes k6; reservar aproximadamente5–7h con builds,
restauración, reposo, exportación y comprobaciones. Es estimación, no medición.

Recursos: conservar backend/PostgreSQL2CPU y2GiB cada uno; k62CPU/4GiB;
Prometheus0,5CPU/512MiB, Grafana0,5/384MiB, exporter/Mailpit0,25/128MiB.
VM WSL2 con10GiB; host i7-9700/16GB. Son techos, no reservas físicas. No mover
Docker/PG ni cambiar la aplicación para sostener la carga. Si hay OOM, swap
sostenido, exportación incompleta o limitación del generador, conservar el
intento y resolverlo antes de acreditar capacidad. Un SLO incumplido con
generador válido sí es resultado. No borrar intentos ni seleccionar los mejores.

## 1. Conservar lo existente y abrir el worktree nuevo, después del tag aprobado

Abrir Git Bash en el worktree v0.2.0 que ya usaste. No repetir respaldos,
renombres, generación de plantillas ni los seis pilotos. No iniciar dos campañas
a la vez: se reutilizarán proyecto Docker, PG y volumen exclusivo ya aislados.

```bash
set -euo pipefail
export MSYS_NO_PATHCONV=1
BASE_WORKTREE="$(pwd -W)"
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
git fetch origin main --tags
git rev-parse --verify 'v0.2.1^{commit}'
test "$(git rev-parse 'v0.2.1^{commit}')" = 9934ae72f2fc80cbfef73350340662218c8049c3
if test -e ../urbanpulse-exp2-v021; then
  test "$(git -C ../urbanpulse-exp2-v021 rev-parse HEAD)" = 9934ae72f2fc80cbfef73350340662218c8049c3
  test -z "$(git -C ../urbanpulse-exp2-v021 status --porcelain)"
else
  git worktree add --detach ../urbanpulse-exp2-v021 v0.2.1
fi
cd ../urbanpulse-exp2-v021
NEW_WORKTREE="$(pwd -W)"
test -z "$(git status --porcelain)"
node scripts/performance/block2/reference.mjs git v0.2.1
mkdir -p scripts/performance/exp2-capacity
for f in resources.compose.yml photos.compose.yml pool-43750.json samples-10000.json; do
  test -f "$BASE_WORKTREE/scripts/performance/exp2-capacity/$f"
  if test -f "scripts/performance/exp2-capacity/$f"; then
    cmp -s "$BASE_WORKTREE/scripts/performance/exp2-capacity/$f" "scripts/performance/exp2-capacity/$f"
  else
    cp "$BASE_WORKTREE/scripts/performance/exp2-capacity/$f" scripts/performance/exp2-capacity/
  fi
done
if test -f "$BASE_WORKTREE/.env"; then
  if test -f .env; then cmp -s "$BASE_WORKTREE/.env" .env; else cp "$BASE_WORKTREE/.env" .env; fi
fi
```

Si ya existe ese worktree se comprueba SHA/limpieza y se reutiliza sin sobrescribir
archivos. Si una copia local difiere, detenerse y contrastarla, nunca reemplazarla
automáticamente. `.env` y las entradas de ensayo son locales/ignoradas:
no subirlas. Conservar originales y resultados anteriores en el worktree viejo/E:.
No ejecutar clean por rutina: el worktree nuevo no arrastra target antiguo.
Si una corrección local exige limpiar Maven en Windows, usar
`cmd.exe /c mvnw.cmd clean` en Git Bash con MSYS_NO_PATHCONV=1; no cambiar el
wrapper ni regenerar la base por el fallo de descarga observado con ./mvnw.

```bash
export COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020 COMPOSE_PATH_SEPARATOR='|'
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml|scripts/performance/exp2-capacity/photos.compose.yml'
export EXP2_BACKEND_CPUS=2 EXP2_BACKEND_MEMORY=2147483648
export EXP2_POSTGRES_CPUS=2 EXP2_POSTGRES_MEMORY=2147483648
export EXP2_K6_CPUS=2 EXP2_K6_MEMORY=4294967296
export ACCOUNTS=volume SIZE=10000 URBANPULSE_CONTEXT_IMPORT_ENABLED=false
export VOLUME_WORK_DB=urbanpulse_bench VOLUME_DB_SERVICE=postgres
export BACKEND_DB_NAME=urbanpulse_bench SPRING_PROFILES_ACTIVE=dev,perf SPRING_APPLICATION_JSON=''
set +x
export JWT_SECRET="$(docker inspect urbanpulse-backend --format '{{json .Config.Env}}' | node -e 'let s="";process.stdin.on("data",x=>s+=x);process.stdin.on("end",()=>{const v=JSON.parse(s).find(x=>x.startsWith("JWT_SECRET="));if(!v)process.exit(1);process.stdout.write(v.slice(11));});')"
test -n "$JWT_SECRET"
test "$(docker volume inspect urbanpulse_exp2_v020_photos --format '{{index .Labels "urbanpulse.purpose"}}')" = exp2-v020
test "$(docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Name}}{{end}}{{end}}')" = urbanpulse_exp2_v020_photos
node scripts/performance/block2/reference.mjs compose-live "$BASE_WORKTREE" "$NEW_WORKTREE"
docker info --format 'CPUs={{.NCPU}} RAMbytes={{.MemTotal}}'
docker compose --profile loadtest config --format json | node -e 'let s="";process.stdin.on("data",x=>s+=x);process.stdin.on("end",()=>{const k=JSON.parse(s).services.k6;if(Number(k.cpus)!==2||Number(k.mem_limit)!==4294967296)process.exit(1);console.log("k6 quotas OK");});'
printf '%s  %s\n' 49d8611eb6a672ab72f6c3ba1fd419c44ce5de3da0d3843cde7b81b3b490e00c scripts/performance/exp2-capacity/pool-43750.json | sha256sum --check
printf '%s  %s\n' 07772a87c415a28741c75a9893ec416a4f15a9ee7868186b0ad24b1725c3c2de scripts/performance/exp2-capacity/samples-10000.json | sha256sum --check
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_ref_10000 -Atc 'select fingerprint from dataset_info' | tr -d '\r' | grep -Fx 8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f
```

El proyecto/volumen conserva el nombrev020 para proteger los datos existentes;
la referencia oficial real la identifican tag/SHA/kit/condición en meta.json.
`compose-live` compara entorno completo, cuotas y volúmenes de backend/PG en
memoria, sin imprimir secretos. No publicar volcados completos de Compose/inspect.
No generar otra plantilla ni ejecutar el generate del LEEME de José.

## 2. Preparar una tanda oficial en el worktree existente v0.2.1

No repetir cualificación ni pilotos. Ejecutar primero la sección1 para recuperar
los exports y comprobar identidad/pool/volumen/cuotas; reutiliza ambos worktrees.
**Antes de cada tanda**, arrancar la monitorización de la sección3 y registrar
el host. Si hay OOM, swap sostenido o evidencia incompleta, conservar el intento
y pausar; un fallo de SLO o Insufficient VUs por sí solo no se descarta ni se repite.

```bash
run_exp2_batch() {
RUN_KIND="$1"
NAME="$2"
PROFILE="docs/specs/search/009-capacidad-picos/campaign-v021/profiles/$NAME.json"
if [[ "$RUN_KIND" == qualify ]]; then
  test "$NAME" = map-fixed-320
  CONDITION=qualify-map-fixed-v021
  REPETITIONS=1
else
  test "$RUN_KIND" = official
  test "${EXP2_CENSORED_PROTOCOL_ACCEPTED:-no}" = yes
  REPETITIONS=3
  case "$NAME" in
    create-closed|create-ramping|map-closed|map-ramping) CONDITION="official-${NAME}-v021" ;;
    create-fixed*) CONDITION=official-create-fixed-v021 ;;
    map-fixed-*) CONDITION=official-map-fixed-v021 ;;
    *) exit 1 ;;
  esac
fi
test "$(git rev-parse HEAD)" = "$(git rev-parse 'v0.2.1^{commit}')"
test -z "$(git status --porcelain)"
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
if [[ "$NAME" == create-* ]]; then
  POOL=scripts/performance/exp2-capacity/pool-43750.json
  if [[ "$NAME" == create-fixed* ]]; then POOL=scripts/performance/exp2-capacity/samples-10000.json; fi
  cp "$POOL" scripts/performance/exp2-capacity/samples.json
  node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
else
  node scripts/performance/block2/capacity-config.mjs "$PROFILE" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
fi
BATCH_DIR="scripts/performance/exp2-capacity/monitoring/${NAME}-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$BATCH_DIR"
cp "$PROFILE" "$BATCH_DIR/profile.json"
cp scripts/performance/exp2-capacity/operations.json "$BATCH_DIR/operations.json"
set +e
scripts/performance/run.sh exp2-capacity "$REPETITIONS" --condition "$CONDITION" --size 10000 2>&1 | tee "$BATCH_DIR/runner.log"
RUNNER_EXIT=${PIPESTATUS[0]}
set -e
printf '%s\n' "$RUNNER_EXIT" > "$BATCH_DIR/runner-exit.txt"
# Revisar los tres runId antes de continuar: no repetir una tanda por un SLO rojo.
}
```

La cualificación ya ejecutada queda conservada. Solo lectura, sin otra carga:

```bash
QUALIFY_RESULTS=scripts/performance/results/exp2-capacity/qualify-map-fixed-v021
test -d "$QUALIFY_RESULTS"
```

Para revisar sus originales, sin escribir dentro del árbol de resultados:

```bash
QUALIFY_RESULTS=scripts/performance/results/exp2-capacity/qualify-map-fixed-v021
node scripts/performance/kit/privacy.mjs "$QUALIFY_RESULTS"
node scripts/performance/kit/report.mjs "$QUALIFY_RESULTS" --repetitions 1
```

Revisar p50/p95/p99,throughput,HTTP/checks,descartes y logs InsufficientVUs;
enviar resumen,meta y CSV ya saneados, sin.env ni claves. Con una repetición
solo se cualifica el adaptador/generador: no se acredita capacidad ni variabilidad.
Comprobar diez logins de operador, presupuesto50/100 y cuotas efectivas.
Guardar meta/summary/samples y el intento incluso si falla. Informar por nivel
la tasa ofrecida/realizada, descartes, VUs agotados y SLO: un nivel censurado no
acredita sostener la tasa ofrecida. No ajustar VUs ni atribuir todos los descartes
al servidor. Conservar privacidad y comparar el meta del nuevo ensayo con
un original completo de los pilotosv020 de la misma máquina/aplicación:

```bash
# Sustituir solo las dos rutas por los meta.json reales; no editar su contenido.
node scripts/performance/block2/reference.mjs meta RUTA_META_PILOTO_V020 RUTA_META_CUALIFICACION_V021
```

La comprobación exige evidencia completa y compara dataset/Flyway/recuentos,
perfiles/configuración registrados, CPU/RAM/imágenes de backend/PG y versiones
Java/PG/k6. No compara latencias como criterio de identidad ni ignora cuotas
ausentes. No sustituye compose-live ni las capturas del contenedor k6 temporal.

## 3. Monitorización y campaña

Con el protocolo aprobado, usar RUN_KIND=official y cada NAME de la tabla, una
configuración cada vez y tres repeticiones por invocación. No ejecutar tres
veces repetición1 ni renombrar meta. Fijas comparten CONDITION por operación
para comparar tasas; distinguirlas por parameters.profile.rate y conservar33runs.

Tras identidad efectiva y comprobaciones del host, habilitar esta puerta en la
terminal que conserva la función. Acepta el protocolo censurado; no altera el
resultado preliminar ni afirma que 320/s sea sostenible:

```bash
export EXP2_CENSORED_PROTOCOL_ACCEPTED=yes
run_exp2_batch official create-closed
run_exp2_batch official create-fixed
run_exp2_batch official create-fixed-20
run_exp2_batch official create-fixed-40
run_exp2_batch official create-ramping
run_exp2_batch official map-closed
run_exp2_batch official map-fixed-40
run_exp2_batch official map-fixed-80
run_exp2_batch official map-fixed-160
run_exp2_batch official map-fixed-320
run_exp2_batch official map-ramping
```

No pegar las once llamadas de golpe: una tanda cada vez, comprobando archivo,
privacidad, reposo y las evidencias de la sección siguiente antes de continuar.
Cada llamada oficial ejecuta3repeticiones; no repetir una tanda para elegir la mejor.
En otra Git Bash del worktree nuevo, conservar los mismos exports anteriores:

```bash
mkdir -p scripts/performance/exp2-capacity/monitoring
CSV="scripts/performance/exp2-capacity/monitoring/resources-$(date -u +%Y%m%dT%H%M%SZ).csv"
printf 'timestamp,container,cpu,memory_usage,pids\n' > "$CSV"
while true; do
  NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  docker stats --no-stream --format "$NOW,{{.Name}},{{.CPUPerc}},{{.MemUsage}},{{.PIDs}}" >> "$CSV"
  sleep 4
done
```

Ese CSV conserva MemUsage como usado/límite en una columna; no es el formato
de los CSV anteriores. No modificar aquellos ni deducir fases por presencia
del contenedor. Detener el monitor con Ctrl-C al finalizar el batch. Mientras
k6 exista: inspeccionar sus NanoCpus/Memory/OOMKilled y preservar hora UTC;
usar Docker Desktop y `wsl.exe -e sh -c 'free -m; vmstat 1 5'` para host/VM.
Guardar Prometheus/Grafana por repetición: CPU/RAM/GC, Hikari activo/pendiente,
conexiones/bloqueos PostgreSQL y colas/outbox/contexto/duplicados observables.
Una serie ausente es no medida. No declarar cuellos de botella sin correlación.

Tras CADA tanda oficial de altas, únicamente al acabar su tercera repetición:

```bash
node scripts/performance/kit/idle.mjs --since "$(date +%s)" --timeout 300
docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_bench -c 'select count(*) as incidents from incidents; select count(*) as candidates from duplicate_candidates;' | tee "$BATCH_DIR/final-sql-r3.txt"
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

Inicial10000 por restauración/huella/reposo previo. Para r1/r2, contar TODAS las
altas201 en samples.json.gz, incluidas warmup/rampas/grace (procedimiento de José):

```bash
node scripts/performance/block2/count-created.mjs RUTA_ORIGINAL_samples.json.gz
```

Final derivado=10000+201. r3 debe coincidir con SQL tras reposo; candidatos SOLO
de r3, no medidos en r1/r2. Ante escrituras inciertas o discordancia, conservar
evidencia y resolver antes de acreditar recuentos, sin borrar fallos de SLO.
Guardar runner.log: acredita reposo previo, no drenaje posterior de r1/r2.

Antes de cada tanda, y después de terminarla, conservar una captura del host:

```bash
mkdir -p scripts/performance/exp2-capacity/monitoring
HOST_LOG="scripts/performance/exp2-capacity/monitoring/host-$(date -u +%Y%m%dT%H%M%SZ).txt"
date -u > "$HOST_LOG"
wsl.exe -e sh -c 'free -m; vmstat 1 5' >> "$HOST_LOG"
powershell.exe -NoProfile -Command 'Get-CimInstance Win32_OperatingSystem | Select-Object TotalVisibleMemorySize,FreePhysicalMemory; Get-CimInstance Win32_PageFileUsage | Select-Object CurrentUsage,PeakUsage; Get-CimInstance Win32_PerfFormattedData_PerfOS_Memory | Select-Object AvailableMBytes,PagesInputPersec' >> "$HOST_LOG"
```

Estas capturas no prueban ausencia de swap durante toda la carga. Mantener
vmstat/monitorización durante el ensayo si aparece presión del host. No cerrar
servicios del experimento ni cambiar cuotas entre repeticiones. Archivar el
estado del host aunque el resultado empeore; no seleccionar los intentos mejores.

## 4. Análisis, informe y archivo

Usar summary.json por operación/escenario para p50/p95/p99 y SLO, contadores
para throughput/errores/checks/dropped_iterations, y windows.mjs para ventanas
de10s. K=3ventanas completas consecutivas con≥100muestras, p95>2×referencia
local; confirmar en2de3repeticiones. Si no alcanza evidencia, no verificable.
No promediar percentiles ni mezclar rampa con meseta; informar mediana/rango de
las tres repeticiones y tasas ofrecidas/reales por nivel. Ver
[informe](../../../../informe-calidad/exp2-capacidad.md) y
[análisis común](../../../../../scripts/performance/block2/ANALYSIS.md).

```bash
node scripts/performance/kit/windows.mjs RUTA_samples.json.gz --window 10 --min-samples 100 > RUTA_windows.json
node scripts/performance/block2/kit-results-cli.mjs windows --input RUTA_windows.json --operation incident_map > RUTA_windows-validada.json
# index.json según ANALYSIS.md: cada nivel con tres meta/summary originales,
# scenario y measureSeconds del manifiesto. En fijas agrupar por tasa, sin editar metas.
node scripts/performance/block2/kit-results-cli.mjs capacity --input RUTA_index.json --operation incident_map > RUTA_capacidad.json
```

Para altas usar create_incident. Conservar originales y análisis fuera de su
árbol; no modificar condition/repetition/runId/thresholds. Exportar tablas y
gráficas: carga→latencia/throughput/error/descartes y series servidor alineadas.
Los datos HTTP son k6; CPU/memoria/pools/colas son observabilidad. Las hipótesis
no son resultados. Recuperación tras pico pertenece a Javier/Exp3.

La capacidad sostenible observada será el último escalón que cumpla SLO,
errores funcionales y tasa ofrecida en tres repeticiones, informando cualquier
descarte. Los niveles censurados se conservan como tales, sin extrapolar un
máximo físico ni atribuir causalidad exclusiva a Hikari/CPU. El criterio K y
los SLO no cambian. Javi cualifica Exp3 en su máquina; al terminar se le enviarán
los resultados de altas y las condiciones del PC, sin transferir tasas como garantía.

Archivo en E:, después de privacidad y de revisar las tres repeticiones:

```bash
ARCHIVE_ROOT=/e/UrbanPulse-exp2-v021
mkdir -p "$ARCHIVE_ROOT"
RESULTS="scripts/performance/results/exp2-capacity/$CONDITION"
node scripts/performance/kit/privacy.mjs "$RESULTS" | tee "$BATCH_DIR/privacy.log"
DEST="$ARCHIVE_ROOT/$(basename "$BATCH_DIR")"
test ! -e "$DEST"
mkdir -p "$DEST"
cp -R "$BATCH_DIR" "$DEST/monitoring"
cp -R "$RESULTS" "$DEST/results"
cp scripts/performance/exp2-capacity/monitoring/resources-*.csv "$DEST/monitoring/"
cp scripts/performance/exp2-capacity/monitoring/host-*.txt "$DEST/monitoring/"
(cd "$DEST" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS && sha256sum --check SHA256SUMS)
```

El archivo de las tasas fijas puede contener las tasas ya completadas: se
conserva esa procedencia y se agrupan resultados por tasa, sin renombrar meta.
No copiar .env, claves, backups de BD ni URL firmadas. No borrar los originales.

Archivar en E: cada batch (CSV, logs, perfil/manifiesto, originales y hashes),
tras privacy; no incluir .env, claves ni volcados de configuración sensibles.
No limpiar resultados/volúmenes al archivar. Registrar tamaño real del primer
batch; reservar inicialmente10GiB en C: y20GiB en E:, estimación conservadora
no medida. Si no basta, pausar antes del siguiente batch, conservar lo creado
y archivar; no mover PG/Docker ni recortar raw samples.

Los seis pilotos originales se conservan como preliminares con su v0.2.0,
kit1.0.0, cuotas/runIds y metadatos propios:
[19/12](https://github.com/josejavigb/urbanpulse-/blob/627cc031/docs/specs/search/009-capacidad-picos/campaign-v020/pilot-20261219.md),
[27/12](https://github.com/josejavigb/urbanpulse-/blob/627cc031/docs/specs/search/009-capacidad-picos/campaign-v020/pilot-20261227.md).
No son repeticiones oficialesv021 ni se recalculan sus metadatos.
