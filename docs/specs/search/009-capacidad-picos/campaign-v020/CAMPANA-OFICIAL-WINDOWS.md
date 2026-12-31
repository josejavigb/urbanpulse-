# Campaña oficial Exp2 · Windows / Git Bash · protocolo para cerrar con Nacho

> **Histórico: no ejecutar los comandos v0.2.0 de este documento.** El29/12
> Nacho aprobó #414 y confirmó matriz y VUs; #373/#414 ya están en main95200f5e.
> La guía vigente es [campaña v0.2.1](../campaign-v021/README.md), con33ejecuciones
> y solo una cualificación adicional320/s. #426 y tagv0.2.1 ya disponibles:
> SHA9934ae72f2fc80cbfef73350340662218c8049c3,kit1.1.0; oficiales pendientes
> de cualificación e identidad efectiva del PC.
> Los seis pilotos y sus hashes/metadatos v0.2.0 se conservan sin reinterpretarlos.

Refs #238/#370. **Guía preparada, mediciones oficiales no iniciadas.** Los seis
pilotos están [registrados](pilot-20261227.md); no cuentan como repeticiones
oficiales. No tocar main/develop ni modificar el worktree congelado.

**Actualización28/12: NO ejecutar aún los comandos oficiales de esta guía.**
[Nacho ha respondido](https://github.com/josejavigb/urbanpulse-/pull/370#pullrequestreview-6532092180):
acepta las altas y el criterio de degradación; pide mapa fijo/creciente a
40/80/160/320iteraciones/s y compartir las10cuentas mediante una hotfix contra
main para medir Exp2 en v0.2.1. Esto cambia la referencia exclusiva v0.2.0 y
la restricción de no tocar main fijadas por Juanjo. Falta su confirmación antes
de preparar ese cambio de protocolo/rama. No se ha modificado ningún tag,
kit/adaptador ni entorno. La matriz/comandos siguientes conservan la propuesta
anterior de v0.2.0; no son todavía el protocolo definitivo aprobado.

## 1. Qué está acordado y qué falta antes de ejecutar

Acordado: v0.2.0 SHA `0caed20e6d7322adeb5eec5608a46eb3f54c324b`, dataset v2,
N10000/semilla42/2026-11-01, HS256, kit 1.0.0, imagen k6 1.2.2, SLO 2026-12-08,
restauración por repetición y pool de José sin reserializar. Su distribución
sintética está aceptada como limitación, no cobertura municipal. Configuración
aprobada para pilotos: VM 10 GiB y k6 2 CPU/4 GiB, resto sin cambios.

**Respuesta de Nacho y decisiones restantes, antes de la campaña:**

1. Altas aceptadas como están propuestas. Mapa: solicita fijas y creciente
   40/80/160/320iteraciones/s, en lugar de10/20/40; no se cambia a posteriori
   tras ver oficiales ni se declara capacidad si limita el generador.
2. Para compartir las10cuentas con másVUs propone corregir adaptador/setup en
   hotfix contra main y medir Exp2 en v0.2.1, con aplicación idéntica y cambio
   de scripts declarado. Falta confirmación de Juanjo al cambio de referencia;
   después habrá que fijar SHA/kit, verificar diff de aplicación vacío y
   cualificar el adaptador corregido. No mezclar versiones ni parchear v0.2.0.
3. Política de degradación CONFIRMADA: K=3ventanas completas consecutivas de
   10s, ≥100muestras, p95>2×referencia local y confirmación en2/3repeticiones.
   SLO estrictos sin cambios; faltas de evidencia siguen siendo no verificable.
**Crecimiento/reposo resuelto con José en #238 el 28/12:** no hace falta
modificar runner. Inicial N10000 por referencia restaurada/huella y reposo
previo; finales r1/r2 derivados de todas las altas con 201 (warmup, rampas,
mesetas y grace); r3 después de reposo y SQL para contrastar ese conteo.
Candidatos SOLO de r3, no medidos en r1/r2. Guardar salida del runner para
acreditar reposo previo. Eso no afirma drenaje posterior de r1/r2. Procedimiento
comprobado por Juanjo sobre tres archivos originales: 1230/11129/9189 altas201,
coincidentes con SQL final−10000; [registro](pilot-20261227.md#comprobacion-del-crecimiento-sin-modificar-el-runner).
El conteo no fue repetido aquí sin los samples originales. Faltan únicamente
la autorización al cambio de referencia y la adaptación/verificación del nuevo
protocolo. Ya no falta la respuesta de Nacho sobre matriz/degradación/versionado.

No hay otra aprobación de memoria pendiente para pilotos ni otro piloto
programado. La ralentización ligera de Windows se conserva como observación,
no como prueba de swap. Oficiales requieren registrar OOM/swap/cuotas efectivas.

## 2. Matriz propuesta (sin cambiar tasas tras ver resultados oficiales)

| Perfil de entrada | Niveles | Pool activo | Horizonte por repetición |
|---|---|---|---:|
| create-closed | 10/25/50 VUs, pacing 1 s | pool-43750.json | 470 s |
| create-fixed / create-fixed-20 / create-fixed-40 | 10 / 20 / 40 iteraciones/s, separados | samples-10000.json en las tres | 160 s cada uno |
| create-ramping | 10/20/40 iteraciones/s | pool-43750.json | 470 s |
| map-closed | 2/5/10 VUs, pacing 1 s | ninguno | 470 s |
| map-fixed / map-fixed-20 / map-fixed-40 | 10 / 20 / 40 iteraciones/s, separados | ninguno | 160 s cada uno |
| map-ramping | 10/20/40 iteraciones/s | ninguno | 470 s |

Diez configuraciones, tres repeticiones cada una: 30 ejecuciones, **8520 s =
142 min** de horizontes k6, no duración total garantizada. Reservar 4–6 h en
bloques, según build/restauración/arranque/reposo/exportación. No estimar ese
coste con los 1,4 s de una sola restauración. En cada batch, registrar duración
real; se pueden separar días manteniendo condiciones y sin actualizaciones.
Cada ejecución queda muy por debajo de la hora del JWT; setup autentica de nuevo.

Cuotas propuestas para toda la campaña: backend 2 CPU/2 GiB, PostgreSQL 2 CPU/
2 GiB, k6 2 CPU/4 GiB, Prometheus 0,5 CPU/512 MiB, Grafana 0,5/384 MiB,
exporter 0,25/128 MiB y Mailpit 0,25/128 MiB: total de techos 7,5 CPU/9,125 GiB,
no reserva física. Host i7-9700, 8 núcleos/hilos y 15,94 GiB. VM 10 GiB nominal
no garantiza margen; registrar MemTotal y presión Windows. No mover Docker/PG.
Los pilotos con 1,5 GiB no se mezclan como repeticiones de estas condiciones.

## 3. Preparación ya hecha: solo verificar y reanudar

Git Bash en el worktree v0.2.0 existente. Usar apartados **0 y 4** de
[POOL-Y-VOLUMEN-WINDOWS.md](POOL-Y-VOLUMEN-WINDOWS.md): SHA limpio, exports
MSYS_NO_PATHCONV/Compose de tres archivos, cuotas numéricas, clave existente
sin mostrarla, etiqueta del volumen exclusivo, hashes y huella de referencia.
**No repetir** generación, respaldo inicial, rename de contenedores ni pilotos.
No copiar código del kit/backend desde develop ni ejecutar mvnw clean/generate.

```bash
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
test "$EXP2_K6_MEMORY" = 4294967296
docker info --format 'CPUs={{.NCPU}} RAMbytes={{.MemTotal}}'
docker inspect urbanpulse-backend urbanpulse-db --format '{{.Name}} NanoCpus={{.HostConfig.NanoCpus}} CpuQuota={{.HostConfig.CpuQuota}} CpuPeriod={{.HostConfig.CpuPeriod}} Memory={{.HostConfig.Memory}} OOM={{.State.OOMKilled}}'
powershell.exe -NoProfile -Command 'Get-PSDrive C,E | Select-Object Name,Used,Free; Get-CimInstance Win32_OperatingSystem | Select-Object TotalVisibleMemorySize,FreePhysicalMemory'
```

Conservar programas abiertos/plan energético y hora UTC del equipo; cerrar
cargas ajenas prescindibles y no ejecutar otros experimentos. Sincronizar reloj
Windows antes, no cambiarlo durante la carga. No confundir memoria host con VM.

Tras el acuerdo del apartado 1, copiar SOLO los diez JSON aprobados al directorio
ignorado `scripts/performance/exp2-capacity/profiles-official/`. Mantener originales
preliminares. Cambiar únicamente su etiqueta `purpose` a
`official-exp2-approved-configuration`, sin cambiar cargas ni algoritmos:

```bash
node --input-type=module <<'JS'
import {readFileSync,mkdirSync,writeFileSync,existsSync} from 'node:fs';
import assert from 'node:assert/strict';
import {capacityExecution} from './scripts/performance/block2/kit-execution.mjs';
const base='scripts/performance/exp2-capacity/';
mkdirSync(base+'profiles-official',{recursive:true});
const names=['create-closed','create-fixed','create-fixed-20','create-fixed-40','create-ramping',
  'map-closed','map-fixed','map-fixed-20','map-fixed-40','map-ramping'];
for(const slug of names) {
  const name=slug+'.json';
  const p=JSON.parse(readFileSync(base+'profiles/'+name));
  const q={...p,purpose:'official-exp2-approved-configuration'};
  assert.deepEqual(capacityExecution(p),capacityExecution(q));
  const out=base+'profiles-official/'+name;
  if(existsSync(out)) throw new Error('No sobrescribir: '+out);
  writeFileSync(out,JSON.stringify(q,null,2)+'\n');
}
JS
test -z "$(git status --porcelain)"
```

Los JSON son entradas externas permitidas, no cambios al código congelado.
Guardar aprobación/JSON/hashes antes de medir. Si Nacho cambia la matriz, parar
este procedimiento y adaptar/verificar la entrada aprobada, no ejecutar lo viejo.

## 4. Monitorización en una segunda ventana

Antes de cada batch de tres repeticiones, en Git Bash con MSYS_NO_PATHCONV=1,
iniciar el CSV del bloque de monitorización de COMMANDS.md. Nombre diferente
por batch; conservarlo también en E:. El CSV continuo permite distinguir cada
contenedor temporal de k6; sus tiempos no sustituyen phase/scenario del kit.
Capturar además cuotas del k6 mientras exista (apartado 0 de la guía de pool).

```bash
wsl.exe -e sh -c 'free -m; vmstat 1 5'
```

Repetir esa observación durante la carga o mantener el monitor del sistema;
mirar si/so para swap sostenido, CPU/RAM del host y k6, OOM, errores de salida,
disco y actividad de otras apps. Swap ocupado no implica intercambio sostenido.
Si el generador queda limitado o hay OOM/fallo de exportación, parar, conservar
el intento y resolver la condición antes de repetir. No borrar el intento ni
reclasificar descartes como error del servidor. Una latencia alta o threshold
incumplido en la API con generador válido **sí es un resultado**, no motivo para
cancelar/optimizar hasta hacerlo pasar. El runner admite salida k6=99 por SLO.

Guardar rango UTC y capturas/exportación común de Grafana/Prometheus de cada
repetición: CPU/memoria/GC, Hikari activo/pendiente/adquisición, conexiones/esperas/
bloqueos PostgreSQL, ejecutores/outbox y trabajo asíncrono observable. Si falta
una serie, declararla no medida; no inventar atribuciones por listener.

## 5. Ejecutar UNA configuración, tres repeticiones

**Solo tras cerrar apartado 1.** Dejar exportaciones y monitor activos. En la
terminal principal elegir NAME de la matriz. Cambiarlo una vez por batch;
los tres perfiles fijos son tres configuraciones, no una rampa:

```bash
NAME=create-closed
PROFILE="scripts/performance/exp2-capacity/profiles-official/$NAME.json"
case "$NAME" in
  create-closed) CONDITION=official-create-closed-v020 ;;
  create-ramping) CONDITION=official-create-ramping-v020 ;;
  create-fixed*) CONDITION=official-create-fixed-v020 ;;
  map-closed) CONDITION=official-map-closed-v020 ;;
  map-ramping) CONDITION=official-map-ramping-v020 ;;
  map-fixed*) CONDITION=official-map-fixed-v020 ;;
  *) printf 'Perfil no aprobado\n'; exit 1 ;;
esac
# Repetir ANTES de cada batch la comprobación completa de huella del apartado 4 de la guía de pool:
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
if [[ "$NAME" == create-* ]]; then
  POOL=scripts/performance/exp2-capacity/pool-43750.json
  if [[ "$NAME" == create-fixed* ]]; then POOL=scripts/performance/exp2-capacity/samples-10000.json; fi
  cp "$POOL" scripts/performance/exp2-capacity/samples.json
  node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
else
  node scripts/performance/block2/capacity-config.mjs "$PROFILE" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
fi
```

Parar si falla cualquier paso. Guardar operations.json/perfil con nombre del
batch fuera del fichero activo ANTES de pasar al siguiente. Los valores ya
quedan en meta, pero se preserva además la entrada exacta. Después:

```bash
BATCH_DIR="scripts/performance/exp2-capacity/monitoring/${NAME}-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$BATCH_DIR"
set -o pipefail
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size 10000 2>&1 | tee "$BATCH_DIR/runner.log"
```

No lanzar los diez batches sin supervisar. El runner restaura la referencia
antes de cada repetición, usa cuentas del dataset y registra r1/r2/r3. No ejecutar
`run.sh ... 1` tres veces y renombrar meta: produciría tres r1 incompatibles.
Tras terminar, esperar reposo del ÚLTIMO ensayo y capturar su estado final:

```bash
node scripts/performance/kit/idle.mjs --since "$(date +%s)" --timeout 300
# Solo si termina correctamente:
docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_bench -c 'select count(*) as incidents from incidents; select count(*) as candidates from duplicate_candidates;' | tee "$BATCH_DIR/final-sql-r3.txt"
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

No se promete SQL/postreposo de r1/r2: sus finales se derivan como indica el
apartado siguiente, acordado con José. No editar meta ni parchear el runner.
No usar `up backend` con el Compose base: mantener aislamiento y bench.

## 6. Validación y análisis de los artefactos, sin cambiar meta

Cada repetición necesita meta completo/endedAt, SHA limpio del tag, dataset v2/
huella/verifiedAt, recursos y versiones correctos, summary.json y samples.json.gz
por operación. Diferenciar error de ejecución/preparación, generador censurado
y SLO incumplido válido. Mantener todos los intentos y la regla de inclusión
predeclarada; no escoger tres resultados favorables ni quitar los descartes.

Crear fuera del árbol de resultados un grupo de copias por configuración con
solo sus tres runs y **metas intactos**. En fijas todas las tasas mantienen la
misma CONDITION para que el adaptador pueda compararlas; el directorio original
acumulará nueve runs. Agrupar por `meta.parameters.profile.rate`, nunca editar
condition, repetition, runId ni percentiles para agrupar. El kit rechaza r1
repetido si se dan los nueve como si fueran tres; no ignorar ese error.

Ejemplo de agrupación offline (para el NAME/CONDITION recién ejecutado):

```bash
export NAME CONDITION
node --input-type=module <<'JS'
import {readdirSync,readFileSync,mkdirSync,cpSync,existsSync} from 'node:fs';
import {join} from 'node:path';
import assert from 'node:assert/strict';
const {NAME,CONDITION}=process.env;
const profile=JSON.parse(readFileSync(`scripts/performance/exp2-capacity/profiles-official/${NAME}.json`));
const src=`scripts/performance/results/exp2-capacity/${CONDITION}`;
const group=`scripts/performance/exp2-capacity/analysis/${NAME}`;
const runs=readdirSync(src).filter(n=>existsSync(join(src,n,'meta.json'))).filter(n=>{
 const m=JSON.parse(readFileSync(join(src,n,'meta.json')));
 return JSON.stringify(m.parameters.profile)===JSON.stringify(profile);
});
assert.equal(runs.length,3,'Se requieren tres runs; conservar intentos y resolver su inclusión antes de agrupar');
const reps=new Set();
for(const n of runs){
 const m=JSON.parse(readFileSync(join(src,n,'meta.json')));
 assert.equal(m.git.sha,'0caed20e6d7322adeb5eec5608a46eb3f54c324b');assert.equal(m.git.dirty,false);
 assert.equal(m.kitVersion,'1.0.0');assert.equal(m.sloVersion,'2026-12-08');assert.ok(m.endedAt);
 assert.equal(Number(m.dataset.scriptVersion),2);assert.equal(Number(m.dataset.size),10000);
 assert.equal(m.dataset.fingerprint,'8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f');
 assert.ok(m.dataset.verifiedAt);assert.equal(m.condition,CONDITION);reps.add(m.repetition);
 assert.equal(m.containers.k6.cpus,2);assert.equal(m.containers.k6.memoryBytes,4294967296);
 for(const c of ['urbanpulse-backend','urbanpulse-db']){assert.equal(m.containers[c].cpus,2);assert.equal(m.containers[c].memoryBytes,2147483648);}
}
assert.deepEqual([...reps].sort(),[1,2,3]);assert.equal(existsSync(group),false,'No sobrescribir análisis previo');
mkdirSync(group,{recursive:true});for(const n of runs)cpSync(join(src,n),join(group,n),{recursive:true,errorOnExist:true,force:false});
JS
```

### Crecimiento por repetición y comprobación final

Para mapas no se crean incidencias: no ejecutar el conteo de altas. Para altas,
usar el GROUP de tres runs recién validado. La receta original de José para UN
archivo es `zcat samples.json.gz | grep '"metric":"http_reqs"' | grep '"operation":"create_incident"' | grep -c '"status":"201"'`.
No filtrar phase=measure: también cuentan calentamiento/rampas/grace.

La variante Node siguiente lee el mismo formato JSON original con gzip (sin
instalar herramientas), no usa HTTP ni cambia resultados. Exige un punto de
http_reqs por petición, como en el formato congelado, y no oculta un gzip/JSON
inválido como cero. GROUP contiene solo la configuración y tres repeticiones:

```bash
GROUP="scripts/performance/exp2-capacity/analysis/$NAME"
export GROUP
node --input-type=module <<'JS' > "$BATCH_DIR/growth-derived.json"
import {readFileSync,readdirSync,existsSync} from 'node:fs';
import {gunzipSync} from 'node:zlib';
import {join} from 'node:path';
import assert from 'node:assert/strict';
const result=[];
for(const dir of readdirSync(process.env.GROUP)) {
 const run=join(process.env.GROUP,dir);if(!existsSync(join(run,'meta.json')))continue;
 const meta=JSON.parse(readFileSync(join(run,'meta.json')));
 assert.equal(Number(meta.dataset.size),10000);
 assert.ok(meta.parameters.operations.includes('create_incident'));
 let created=0;
 for(const line of gunzipSync(readFileSync(join(run,'create_incident','samples.json.gz'))).toString('utf8').split('\n')) {
  if(!line.trim())continue;const p=JSON.parse(line);
  if(p.type==='Point' && p.metric==='http_reqs' && p.data?.tags?.operation==='create_incident' && p.data.tags.status==='201') {
   assert.equal(p.data.value,1,'Formato distinto: revisar antes de contar');created++;
  }
 }
 result.push({runId:meta.runId,repetition:meta.repetition,initial:10000,successfulCreates201:created,
   derivedFinal:10000+created,candidates:meta.repetition===3?'consultar SQL final-sql-r3.txt':'no medidos'});
}
assert.deepEqual(result.map(r=>r.repetition).sort(),[1,2,3]);
console.log(JSON.stringify(result.sort((a,b)=>a.repetition-b.repetition),null,2));
JS
```

Comparar el derivedFinal de r3 con SQL de incidencias tras reposo: deben coincidir.
Si coincide y no hay escrituras ajenas/resultados inciertos, se acreditan finales
DERIVADOS de r1/r2 con el método acordado. Candidatos de r1/r2: **no medidos**,
nunca cero ni extrapolación. Guardar logs del runner con reposo previo de cada
operación. Si hay timeouts/errores con posible escritura sin 201 o discordancia
SQL, el crecimiento derivado no se acredita: conservar evidencia y consultar
con José. No borrar la repetición ni invalidar automáticamente su resultado
SLO por haber incumplido: distinguir el resultado de rendimiento de la certeza
del recuento. El contador de creaciones no sustituye esta comprobación.

No se escribe ningún dato oficial por generar estas copias. Para el grupo:

```bash
GROUP="scripts/performance/exp2-capacity/analysis/$NAME"
node scripts/performance/kit/report.mjs "$GROUP" > "scripts/performance/exp2-capacity/analysis/$NAME-table.md"
```

En cerrado/creciente esa tabla global es descriptiva, **no capacidad por nivel**.
Por cada run/nivel, usar su scenario declarado en meta.parameters.capacity.levels:

```bash
# Sustituir RUN por uno de los directorios reales y OP por create_incident o incident_map:
node scripts/performance/block2/kit-results-cli.mjs run --operation "$OP" --scenario capacity_1_measure --meta "$RUN/meta.json" --summary "$RUN/$OP/summary.json"
node scripts/performance/block2/kit-samples-cli.mjs --samples "$RUN/$OP/samples.json.gz" --config "$RUN/meta.json"
```

Fijas usan capacity_0_measure; cerrado/creciente: capacity_1_measure,
capacity_3_measure, capacity_5_measure. Guardar salida, no reinterpretar global
como meseta. `kit-results-cli capacity --operation <OP> --input niveles.json`
recibe lista `{load,loadUnit,runs:[{meta,summary,scenario}]}` con los tres pares
de archivos de cada nivel. Rutas relativas al índice; condición/otros parámetros
idénticos salvo rate en las fijas. No mezclar modelos, recursos ni máquinas.

Presentar p50/p95/p99 por repetición y mediana/rango entre tres, throughput,
errores/checks y dropped_iterations por nivel. Nunca promediar percentiles.
`drops/(iteraciones completadas+drops)` usa los contadores del ejecutor, no
HTTP fallido. Los descartes no tienen latencia HTTP; ofrecer 640/s no significa
servir 640/s. Una falta de métrica/repetición/ventana no es cero.

Para K: solo ventanas completas de 10 s, ≥100 muestras y tres consecutivas en
la MISMA meseta; rampas/gaps/ventanas insuficientes rompen secuencia. Confirmar
punto en ≥2/3. El mapa cerrado a 2/5 VUs puede ser no verificable para ventanas,
aunque tenga estadísticas descriptivas. SLO oficial: thresholds del summary
(p50<300,p95<800,p99<1500,error<1 %). Para incumplimiento temporal aplicar
>=800 ms o >=1 %, no `>`; el helper findCapacityPoints congelado usa `>` para
máximos y no resuelve esa igualdad. No convertir una igualdad en cumplimiento.
El estimador por ventanas no sustituye percentiles oficiales del summary.

CPU/Hikari/PG/outbox son correlaciones e hipótesis; no declarar un cuello de
botella sin datos. Si todos los niveles pasan con recursos/cuentas limitados,
informar mayor carga ENSAYADA que cumple, sin capacidad máxima extrapolada.

## 7. Conservación y entrega

Mantener originales en C: y copia verificada en E:. Conservar perfiles/operations,
aprobaciones, meta, summary, muestras comprimidas, CSV, UTC, inspect, versiones,
SQL disponible, estados de reposo y capturas/exportaciones de observabilidad.
No publicar dumps/fotos/.env/tokens/rutas personales. Privacy del kit es necesaria,
no certificación de ausencia de todos los datos personales del archivo.

Presupuesto inicial: **10 GiB libres adicionales en C:** y copia en E:, estimación
de margen no consumo medido. No se han recibido tamaños de samples.json.gz:
antes de oficiales medir con `du -sh scripts/performance/results` y reservar
al menos el crecimiento observado extrapolado a 30 runs más margen, Prometheus
y base de trabajo. Revisar espacio entre batches. No usar prune/down -v.

```bash
ARCHIVE_DIR="/e/UrbanPulse-exp2/official-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$ARCHIVE_DIR"
test ! -e "$ARCHIVE_DIR/results.tar"
tar -cf "$ARCHIVE_DIR/results.tar" scripts/performance/results/exp2-capacity scripts/performance/exp2-capacity
sha256sum "$ARCHIVE_DIR/results.tar" > "$ARCHIVE_DIR/results.tar.sha256"
sha256sum --check "$ARCHIVE_DIR/results.tar.sha256"
tar -tf "$ARCHIVE_DIR/results.tar" > "$ARCHIVE_DIR/files.txt"
```

Conserva también pilotos; no borra el origen. El archivo incluye muestras/entradas:
mantenerlo privado y revisarlo antes de compartir. No crear copia de fotos/BD
bajo ese directorio sin identificarla; los respaldos previos siguen aparte.

Completar `docs/informe-calidad/exp2-capacidad.md` con solo runs oficiales
admitidos, metodología/aprobaciones, tablas, variabilidad, gráficas UTC e hipótesis.
6 de enero: cierre funcional F4; 7–8: medición final/despliegue; 9: margen.
Exp2 mide v0.2.0 independientemente del microservicio. #389 (Nacho) mide otra
etiqueta final con todos los servicios activos; no repetir Exp2 completo allí.
