# Campaña de capacidad · Windows · v0.2.0

**Preflight completado:** seis pilotos preliminares, sin campaña oficial todavía.
Para continuar usar [CAMPANA-OFICIAL-WINDOWS.md](CAMPANA-OFICIAL-WINDOWS.md).
Los pasos de preparación/pilotos siguientes se conservan para reproducir, no
para generar otra referencia ni repetir ensayos ya terminados.

# Continuación vigente con pool y protección de fotos

Para el ordenador ya preparado, seguir primero [POOL-Y-VOLUMEN-WINDOWS.md](POOL-Y-VOLUMEN-WINDOWS.md).
Sustituye los pasos de preparación inicial siguientes: no regenerar la referencia
existente ni repetir respaldo/aislamiento ya completados. Nacho aprobó el
27/12 k6 4 GiB/2 CPU y Docker/WSL2 10 GiB para cerrado/creciente con guardas
de recursos, y aceptó la limitación geográfica sintética. José confirmó
N=10000/v2/seed42/2026-11-01 y entregó el pool. Usar apartado 0 de esa guía.

Exp2 (#238), una máquina por experimento (#369). **Sin resultados oficiales.**
El ensayo preliminar no entra en las tres repeticiones de la campaña.

## 1. Decisiones y requisitos

- Fijado: `v0.2.0`, SHA `0caed20e6d7322adeb5eec5608a46eb3f54c324b`, dataset v2,
  HS256 (`JWT_SECRET`), kit **1.0.0**, SLO `2026-12-08`. No copiar #380/kit 1.1.0,
  RS256, v3 ni migraciones desde develop.
- Inventario: Windows/PowerShell 5.1, WSL2/Ubuntu, Docker Desktop, i7-9700 a 3 GHz,
  8 núcleos/8 hilos, 15,94 GiB RAM. Docker: 8 CPU/7,72 GiB. C: libre 44,2 GiB;
  E: HDD, libre 1,73 TB. Docker ocupa aproximadamente 11 GB.
- Cuotas y diez perfiles: **propuestas para el ensayo**, no resultados ni tasas
  oficiales. José valida referencia y muestras; Nacho confirma tasas/presupuesto
  tras el ensayo. La marca `purpose=pilot-proposal-not-official` lo hace explícito.
- Propuesta de Nacho en #370 adoptada para revisión antes de resultados: K=3
  ventanas completas consecutivas de 10 s; degradación si p95 > 2×p95 de la
  referencia local del mismo modelo/operación; incumplimiento sostenido si
  p95 >=800 ms o error HTTP >=1 %. Confirmar cada punto en ≥2 de 3 repeticiones.
  La igualdad incumple los límites estrictos. También informar p50<300 y p99<1500
  y todos los thresholds del kit por nivel; no reducirlos a una media global.
- Referencia local: primer nivel del mismo modelo/operación, en este PC y con
  iguales cuotas. El resumen de meseta puede servir de referencia si tiene
  muestras suficientes; no convierte sus ventanas de baja frecuencia en válidas.
  Exp1 en otro ordenador no es una referencia absoluta de degradación.

El PDF del profesor, «Práctica sobre atributos de calidad y observabilidad»,
pp. 2 y 4, pide cerrado creciente, llegada fija y llegada creciente, datos
representativos, ≥3 repeticiones, variabilidad y descartes. Los 10/25/50/100 VUs
son **orientativos**: aquí hay 10/25/50 de altas y hasta 10 de mapa. El adaptador
congelado rechaza >50 ciudadanos o >10 operadores: **100 VUs no son ejecutables
con este contrato**, ni 25/50 de mapa. Nacho admite compartir cuentas, pero
el adaptador y setup congelados necesitan un cambio versionado para hacerlo.
Hasta acordarlo no quitar esa protección; véase apartado 6 de la guía vigente.
Si se exigen esos niveles, Nacho debe acordar referencia/versionado;
no modificar silenciosamente v0.2.0. Si el presupuesto acaba sin incumplimiento,
informar capacidad censurada, no que la API tenga capacidad ilimitada.

## 2. Cuotas propuestas y control del generador

| Contenedor | CPU | RAM máxima | Motivo |
|---|---:|---:|---|
| backend | 2 | 2 GiB | Servidor acotado; conservar JVM, Hikari y ejecutores del tag |
| postgres | 2 | 2 GiB | Sin tocar buffers, índices ni configuración SQL |
| k6 | 2 | 1,5 GiB | Reserva para generar y exportar carga |
| prometheus | 0,5 | 512 MiB | Coste de recogida constante |
| grafana | 0,5 | 384 MiB | Capturas fuera de las mesetas medidas |
| postgres-exporter | 0,25 | 128 MiB | Coste de recogida acotado |
| mailpit | 0,25 | 128 MiB | Mantener el servicio del tag |

Suma: 7,5 CPU como **cuotas máximas**, no núcleos exclusivos, y 6,625 GiB.
Quedan aproximadamente 1,10 GiB de Docker para motor/caché/margen, además del
resto de RAM del host para Windows. Docker/WSL y PostgreSQL siguen donde están.
No moverlos a E: ni cambiar heap/pool para que pase el ensayo.

En otra terminal, durante el ensayo:

```bash
docker stats --format '{{.Name}} CPU={{.CPUPerc}} MEM={{.MemUsage}} PIDS={{.PIDs}}'
```

CPU Docker 100 % equivale aproximadamente a un núcleo, no al total. Como guardia
del **generador**, si k6 se mantiene cerca de 160 % de sus 200 %, se acerca al
límite de memoria, tiene OOM o deja de exportar regularmente, parar: todavía no
se atribuyen descartes a la API. Vigilar también disco, VUs y backend/SQL/Hikari.
El límite de cuentas puede censurar aunque k6 tenga CPU libre. Cambiar cuotas
exige repetir el ensayo y fijarlas antes de las tres repeticiones oficiales.
El script congelado carga el pool completo en los contextos de k6; varios
escenarios reservan VUs aunque sus tiempos de carga no se solapen. No se
presupone que 43.750 muestras quepan con holgura en 1,5 GiB: José midió 3,1 GiB
en su máquina. La ampliación 4 GiB/10 GiB está aprobada por Nacho el 27/12;
se comprueba su viabilidad real en los dos pilotos pendientes. El ensayo solo
de mapa de esta guía no acredita esa parte. Si no cabe, acordar con Nacho/José
un perfil/pool viable antes de medir; no optimizar ni parchear el tag.

## 3. Preparación en Git Bash (recomendado)

PowerShell 5.1 no ejecuta `run.sh`. Abrir **Git Bash** desde el repositorio.
Requisitos: Git, Node ≥22.22, Java 17 y Docker Desktop con WSL2:

```bash
git --version
node --version
java -version
docker version
docker compose version
docker info --format 'Docker CPU={{.NCPU}} RAM={{.MemTotal}}'
```

No publicar rutas personales, hostname, números de serie, `.env`, claves ni
JWT. Detener primero el stack de desarrollo con `docker compose --profile app
--profile observability stop`, sin borrar volúmenes: los nombres fijos y puertos
no permiten dos stacks simultáneos. **Parar un contenedor no libera su nombre.**
Si existen `urbanpulse-db` o `urbanpulse-mailpit` de otra instalación, identificar
antes su proyecto y volúmenes, en local:

```bash
docker ps -a --format '{{.Names}}\t{{.Status}}'
docker inspect urbanpulse-db --format '{{ index .Config.Labels "com.docker.compose.project" }}'
docker inspect urbanpulse-db --format '{{range .Mounts}}{{println .Type .Name .Destination}}{{end}}'
docker inspect urbanpulse-mailpit --format '{{ index .Config.Labels "com.docker.compose.project" }}'
```

Solo si pertenecen al stack **anterior**, están parados y los nombres de destino
no existen, se pueden renombrar para conservar contenedores y volúmenes:

```bash
docker stop urbanpulse-db urbanpulse-mailpit
docker rename urbanpulse-db urbanpulse-db-before-exp2
docker rename urbanpulse-mailpit urbanpulse-mailpit-before-exp2
```

Es un ejemplo, no un paso obligatorio: si ya se renombraron, **no repetirlo**;
guardar la correspondencia real de nombres. No renombrar los contenedores cuyo
proyecto sea `urbanpulse-exp2-v020`, ni borrar/prunar volúmenes o datos para
resolver el conflicto. Revisar igual cualquier otro nombre fijo en conflicto,
sin automatizar cambios sobre contenedores ajenos. El proyecto de la campaña
crea sus propios volúmenes; conservar `COMPOSE_PROJECT_NAME` entre sesiones.
No arrancar el Compose antiguo durante los ensayos. Al terminar la campaña,
antes de devolver los nombres originales, liberar solo los nombres ocupados por
el stack del experimento, comprobando sus etiquetas y preservando volúmenes.
Los nombres de contenedor no sustituyen a una copia de seguridad.

Desde el checkout que contiene esta guía:

```bash
EXP2_INPUTS="$(pwd)/docs/specs/search/009-capacidad-picos/campaign-v020"
git fetch origin tag v0.2.0
git worktree add --detach ../urbanpulse-exp2-v020 v0.2.0
cd ../urbanpulse-exp2-v020
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
mkdir -p scripts/performance/exp2-capacity
cp "$EXP2_INPUTS/resources.compose.yml" scripts/performance/exp2-capacity/
cp -R "$EXP2_INPUTS/profiles" scripts/performance/exp2-capacity/
test -z "$(git status --porcelain)"
```

Si el worktree ya existe, **no borrarlo ni crearlo otra vez**: entrar, verificar
SHA/estado y actualizar únicamente las entradas de la carpeta ignorada. No copiar
backend, kit, block2 ni migraciones desde develop. Definir estas variables en
**esa misma terminal** y mantenerla abierta:

```bash
export COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020
export COMPOSE_PATH_SEPARATOR='|'
test -f scripts/performance/exp2-capacity/photos.compose.yml
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml|scripts/performance/exp2-capacity/photos.compose.yml'
export MSYS_NO_PATHCONV=1
export EXP2_BACKEND_CPUS=2 EXP2_BACKEND_MEMORY=2147483648
export EXP2_POSTGRES_CPUS=2 EXP2_POSTGRES_MEMORY=2147483648
export EXP2_K6_CPUS=2 EXP2_K6_MEMORY=1610612736
export JWT_SECRET="$(openssl rand -base64 48)"
export GRAFANA_ADMIN_PASSWORD="$(openssl rand -base64 24)"
export ACCOUNTS=volume
export URBANPULSE_CONTEXT_IMPORT_ENABLED=false
export SIZE=10000
docker compose --profile app --profile observability --profile loadtest config --quiet
docker compose up -d postgres mailpit
cmd.exe /c mvnw.cmd clean
node scripts/volume-data/volume.mjs generate --size "$SIZE" --seed 42 --reference-date 2026-11-01
node scripts/volume-data/volume.mjs verify "urbanpulse_ref_$SIZE"
docker compose --profile app --profile observability up -d --build backend prometheus grafana postgres-exporter
```

En Git Bash de este Windows, `./mvnw clean` falló al descargar Maven; el
responsable completó la limpieza con `cmd.exe /c mvnw.cmd clean` (equivalente a
`cmd.exe /c mvnw\.cmd clean` una vez interpretado el escape de Bash).
`MSYS_NO_PATHCONV=1` debe estar definido también al llamar a `cmd.exe`, para
conservar `/c`. En PowerShell el equivalente es `.\mvnw.cmd clean`, pero el
runner de k6 se sigue ejecutando en Git Bash. En WSL/Linux usar `./mvnw clean`,
no `cmd.exe`. Es un ajuste de invocación local: no cambiar el wrapper ni el tag,
ni omitir `clean` antes de generar la referencia con el código congelado.

Memoria en **bytes** para que el meta de kit 1.0.0 registre números, no `null`
por `Number("1g")`. `SIZE=10000` fue confirmado por José con v2, semilla 42 y
fecha 2026-11-01. No volver a generar la referencia existente. Con altas el
volumen crece durante la repetición: cuantificarlo sin llamarlo saturación pura.
El runner original restaura antes de **cada repetición**.

Alternativa WSL2: mismo Bash, integración Docker habilitada, Git/Node/Java en
Ubuntu y checkout en su sistema Linux. No mezclar Windows y WSL entre
repeticiones. E: es `/mnt/e` en WSL y `/e` en Git Bash.

## 4. Ensayo preliminar que puedes ejecutar ya

Solo mapa, una repetición, sin muestras de escritura pendientes de José:

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/map-fixed.json
CONDITION=pilot-map-fixed-10-v020
node scripts/performance/block2/capacity-config.mjs "$PROFILE" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size "$SIZE"
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

Comprobar el meta en esa misma terminal:

```bash
node --input-type=module <<'JS'
import { readdirSync, readFileSync } from 'node:fs';
const root = 'scripts/performance/results/exp2-capacity/pilot-map-fixed-10-v020';
const name = readdirSync(root).sort().at(-1);
const m = JSON.parse(readFileSync(`${root}/${name}/meta.json`));
if (m.git.sha !== '0caed20e6d7322adeb5eec5608a46eb3f54c324b' || m.git.dirty ||
    m.kitVersion !== '1.0.0' || Number(m.dataset.scriptVersion) !== 2 || !m.endedAt)
  throw new Error('Procedencia o finalización incorrecta: no continuar');
for (const key of ['k6', 'urbanpulse-backend', 'urbanpulse-db']) {
  const c = m.containers[key];
  if (!Number.isFinite(c?.memoryBytes) || c.memoryBytes <= 0 || !Number.isFinite(c?.cpus))
    throw new Error(`Cuota no registrada: ${key}`);
}
console.log({ sha: m.git.sha, kit: m.kitVersion, dataset: m.dataset.scriptVersion,
  fingerprint: m.dataset.fingerprint, containers: m.containers });
JS
```

Revisar summary, muestras comprimidas, autenticación, checks, reposo y consumo
k6. Una repetición es evidencia insuficiente para el informe oficial. Unos
2 min 40 s de carga más arranque/restauración/reposo: reservar 10–20 min, aparte
de generación/build iniciales. Este piloto ya está realizado. Referencia/pool
y recursos están confirmados; quedan los pilotos grandes y tasas oficiales.

### Ensayo ya realizado y pilotos que faltan

El [registro preliminar del 19 de diciembre](pilot-20261219.md) recoge dos
pilotos: fijo a 10/s y creciente 10/20/40/s, sin errores ni descartes comunicados.
El CSV del segundo confirma máximos observados k6 de 25,81 % CPU y 31,71 MiB,
sin indicios de saturación del generador en esas muestras. **No son resultados
oficiales ni acreditan capacidad máxima**. El preflight de mapa propuesto ya se
ha ejecutado; no repetirlo solo para reunir tres pilotos. La carga fija y el
mapa 160/320/640 también están realizados (pilot-20261227.md). Quedan solo los
piloto de altas creciente y la decisión de versión/VUs/tasas del mapa. El
cerrado (20261227T225756Z-r1) ya está registrado en pilot-20261227.md, sin
repetirlo ni incorporarlo como resultado oficial.

En una **segunda ventana de Git Bash**, desde el checkout congelado, comenzar
el registro antes de lanzar cada piloto. No requiere copiar JWT ni variables
secretas a esta ventana; usa la misma conexión Docker. Ctrl+C detiene **este
monitor**, no la terminal donde corre el experimento:

```bash
mkdir -p scripts/performance/exp2-capacity/monitoring
LOG="scripts/performance/exp2-capacity/monitoring/resources-$(date -u +%Y%m%dT%H%M%SZ).csv"
printf 'utc,container,cpu_percent,memory_usage,pids\n' > "$LOG"
while true; do
  docker stats --no-stream --format "$(date -u +%Y-%m-%dT%H:%M:%SZ),{{.Name}},{{.CPUPerc}},{{.MemUsage}},{{.PIDs}}" | tee -a "$LOG"
  sleep 2
done
```

Es muestreo periódico: el máximo registrado es el **máximo observado**, no una
medición continua ni garantía de haber visto todos los picos. No interpretar
la ausencia del contenedor k6 entre operaciones como consumo cero. Conservar
CSV, meta, summary y muestras; anotar OOM, errores de exportación, disco libre
y tiempos de arranque/reposo. La captura posterior del piloto anterior no mide
el máximo de backend/PostgreSQL y no aporta el de k6.

**Piloto de mapa ya realizado** (`20261219T145528Z-r1`): se conservan los
comandos como referencia reproducible, no como una ejecución pendiente:

```bash
CONDITION=pilot-map-ramping-v020
node scripts/performance/block2/capacity-config.mjs scripts/performance/exp2-capacity/profiles/map-ramping.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size "$SIZE"
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

Comprueba la generación/exportación en el mayor perfil abierto de mapa propuesto;
no convierte 40/s en tasa oficial ni garantiza que no haya descartes. Si k6 se
acerca a sus límites, revisar antes de atribuir el resultado al servidor. Las
rampas no acreditan capacidad sostenida; conservar las métricas por meseta.

**Referencia/pool y recursos aprobados; completar preflight efectivo antes**:
un piloto de `create-closed.json` y otro de `create-ramping.json`, una repetición
cada uno, con la cuota de generador acordada en la guía de continuación. El cerrado alcanza 50 VUs y el creciente
reserva más VUs entre escenarios: el piloto de mapa no acredita memoria/coste de
cargar el pool completo por VU ni procesamiento asíncrono de altas. Pasar el mismo
archivo maestro aprobado, no fabricar uno reducido para que el piloto quepa:

```bash
for NAME in create-closed create-ramping; do
  cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp2-capacity/samples.json || break
  CONDITION="pilot-$NAME-v020"
  node scripts/performance/block2/capacity-config.mjs "scripts/performance/exp2-capacity/profiles/$NAME.json" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json || break
  scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size "$SIZE" || break
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION" || break
 done
```

Mantener el monitor durante ambas ejecuciones y comprobar reposo/colas entre ellas.
Los dos pilotos de altas pendientes suman **15 min 40 s de carga**, más
restauraciones, arranques y reposo aún no cronometrados. No hace falta duplicar cada perfil fijo
solo por probarlo: el mapa fijo a 10/s ya ha funcionado y el creciente examina las tasas
superiores; no sustituye las tres repeticiones de cada configuración oficial.

Para cerrar el preflight: quotas numéricas en meta y código/datos correctos;
privacidad y checks correctos; evidencia de CPU/RAM k6 durante el perfil y sin
OOM/fallos de exportación; referencia/pool validados y crecimiento de la BD
cuantificado; tiempos y disco suficientes. Descartes con k6 holgado pero tope de
VUs/cuentas se informan como censura, no como prueba de saturación de la API.
Si hace falta cambiar un perfil o recurso, fijarlo antes de la campaña y repetir
solo el piloto afectado. Referencia/pool y recursos ya confirmados. Faltan comprobar los dos pilotos
y cerrar tasas oficiales/versionado de cuentas de mapa con Nacho.

**Rango superior acordado para explorar (Nacho, 24/12):** 160/320/640/s,
mismos recursos y `maxVUs=10`, sin cambiar los diez perfiles originales. El JSON
exploratorio y los [comandos para los worktrees ya existentes](CONTINUAR-PILOTOS.md)
están separados; no se ha ejecutado ese piloto ni fijado las tasas oficiales.
Si aparecen descartes, distinguir presupuesto VU, generador y servidor, sin
retirar el límite de cuentas ni cambiar SLO. Los 40/s anteriores no demuestran
haber encontrado capacidad máxima.

## 5. Perfiles, muestras, tiempo y almacenamiento

| Operación/modelo | Niveles propuestos | Duración con calentamiento/márgenes | Pool mínimo reservado |
|---|---|---:|---:|
| mapa cerrado | 2, 5, 10 VUs | 470 s | — |
| altas cerrado | 10, 25, 50 VUs | 470 s | 7×6250 = 43.750 |
| mapa/altas llegada creciente | 10, 20, 40/s | 470 s cada uno | altas: 7×5000 = 35.000 |
| mapa/altas llegada fija | 10, 20, 40/s, un JSON por tasa | 160 s por configuración | altas: 10.000, igual en las tres tasas |

Mesetas 120 s, rampas 15 s, calentamiento 30 s, gracefulStop 5 s; pacing
cerrado 1 s. Cada rampa/meseta conserva su escenario del adaptador congelado.
Se necesitan ≥100 muestras por ventana **completa** de 10 s: los niveles bajos
pueden ser «no verificables» para K, aunque se muestren estadísticas descriptivas.
Alargar la meseta no resuelve pocas muestras por ventana. No reducir ese mínimo.
La política temporal se aplica con los límites estrictos anteriores; comprobar
explícitamente los casos de igualdad. `findCapacityPoints` del tag compara sus
máximos con `>`: no usar sin esa comprobación un resultado justo en 800 ms o 1 %
como cumplimiento del SLO, que se acredita con los thresholds oficiales.

La reserva uniforme por escenario es la del kit congelado. Se reduce el pool
cerrado de 91.000 a 43.750 (−52 %) y creciente de 90.000 a 35.000 (−61 %),
reduciendo niveles y el máximo de tasa, **sin acortar mesetas ni reciclar puntos**.
Cada partición cubre target×(duración+grace); en cerrado el pacing 1 s acota
iteraciones. No son cantidades observadas. Un pool maestro validado de 43.750
basta si su orden también es representativo para las particiones/prefijos usados.
Se reutiliza entre configuraciones/repeticiones gracias a la restauración, nunca
entre escenarios de una ejecución. No duplicar puntos para que quepan. José
valida municipio/categorías/densidad, proximidad a la referencia, duplicados
esperados, distribución/orden, huella y tamaño de referencia. Fuera de Git.
En llegada fija se conserva la misma reserva (5000 por escenario) y el mismo
archivo completo/huella en las tres tasas: el adaptador solo permite variar
`rate`, no particiones, condiciones ni otros parámetros de una misma curva.

Diez configuraciones × tres repeticiones: **142 min de carga**. Añadir 30
restauraciones/arranques/reposos (estimación 2–5 min cada uno), generación/build
y archivo: reservar **4–6 h**, ajustándolo con el ensayo. Una referencia de
100.000 tardará más. Si cambian las tasas, recalcular antes de medir.

Con estos perfiles, la cota orientativa conservadora es aproximadamente 53.000
peticiones por pasada de diez configuraciones, 160.000 en tres; presupuestar
para 300.000. k6 escribe varias líneas por petición y comprime; las tareas
asíncronas/WAL impiden dar bytes exactos sin piloto. Reservar **10 GiB libres
adicionales en C:** para resultados/telemetría/WAL/temporales, conservando
**20 GiB libres**; son márgenes de planificación, no tamaños medidos. Escalar
bytes/petición y consumo de Prometheus/WAL con el ensayo. Revisar espacio y
`docker system df` tras cada configuración. No borrar cachés/volúmenes durante
la comparación. Si se alcanza el margen, archivar resultados en E: o parar.

## 6. Ejecución posterior, solo con perfiles confirmados

Registrar en #238 confirmaciones de Nacho/José, huellas, cuotas e inventario.
Sustituir `purpose` por una marca acordada **en las entradas locales**, guardando
su copia; no editar código del tag. Usar condiciones distintas de `pilot-*`.
Ejemplo cerrado de mapa:

```bash
CONDITION=map-closed-v020
node scripts/performance/block2/capacity-config.mjs scripts/performance/exp2-capacity/profiles/map-closed.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size "$SIZE"
```

Altas, solo tras la preparación segura y validación de recursos de POOL-Y-VOLUMEN-WINDOWS.md:

```bash
CONDITION=create-closed-v020
cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp2-capacity/samples.json
node scripts/performance/block2/capacity-config.mjs scripts/performance/exp2-capacity/profiles/create-closed.json scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size "$SIZE"
```

Para ejecutar las diez configuraciones, **usar este bucle en lugar de repetir
los dos ejemplos anteriores**. En llegada fija se conserva la misma condición
en todas las tasas para permitir el análisis por niveles del kit congelado:

```bash
mkdir -p scripts/performance/exp2-capacity/manifests
for NAME in map-closed create-closed map-ramping create-ramping map-fixed create-fixed map-fixed-20 create-fixed-20 map-fixed-40 create-fixed-40; do
  case "$NAME" in
    map-fixed*) CONDITION=map-fixed-v020 ;;
    create-fixed*) CONDITION=create-fixed-v020 ;;
    *) CONDITION="$NAME-v020" ;;
  esac
  ARGS=("scripts/performance/exp2-capacity/profiles/$NAME.json")
  if [[ "$NAME" == create-* ]]; then
    POOL=scripts/performance/exp2-capacity/pool-43750.json
    if [[ "$NAME" == create-fixed* ]]; then POOL=scripts/performance/exp2-capacity/samples-10000.json; fi
    cp "$POOL" scripts/performance/exp2-capacity/samples.json || break
    ARGS+=(scripts/performance/exp2-capacity/samples.json)
  fi
  node scripts/performance/block2/capacity-config.mjs "${ARGS[@]}" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json || break
  cp scripts/performance/exp2-capacity/operations.json "scripts/performance/exp2-capacity/manifests/$NAME.json"
  scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size "$SIZE" || break
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION" || break
done
```

No relanzar el bucle entero después de una interrupción: revisar qué repeticiones
terminaron y continuar solo lo pendiente. Guardar manifiestos/meta originales;
no ejecutar condiciones en paralelo. Archivar después de cada configuración:

```bash
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
mkdir -p /e/UrbanPulse-exp2
tar -cf "/e/UrbanPulse-exp2/$CONDITION.tar" "scripts/performance/results/exp2-capacity/$CONDITION"
tar -tf "/e/UrbanPulse-exp2/$CONDITION.tar" > /dev/null
```

En WSL usar `/mnt/e/UrbanPulse-exp2`. No archivar `.env`, cookies ni claves.
Comprobar privacidad antes de compartir. E: almacena archivos; no la base activa.

Para la tabla común, separar las tasas por **copias sin modificar de meta y
summary**; las muestras crudas permanecen en sus carpetas originales. No pasar
las nueve repeticiones de tasas diferentes a un único `report.mjs`:

```bash
node --input-type=module <<'JS'
import { readdirSync, readFileSync, mkdirSync, copyFileSync } from 'node:fs';
const root = 'scripts/performance/results/exp2-capacity';
const out = 'scripts/performance/results/exp2-analysis';
for (const c of readdirSync(root, { withFileTypes: true }).filter(x => x.isDirectory() && !x.name.startsWith('pilot-'))) {
  for (const r of readdirSync(`${root}/${c.name}`, { withFileTypes: true }).filter(x => x.isDirectory())) {
    const src = `${root}/${c.name}/${r.name}`;
    const m = JSON.parse(readFileSync(`${src}/meta.json`));
    const p = m.parameters.profile;
    const group = c.name + (p.model === 'constant-arrival-rate' ? `-rate-${p.rate}` : '');
    const dest = `${out}/${group}/${r.name}`;
    mkdirSync(dest, { recursive: true });
    copyFileSync(`${src}/meta.json`, `${dest}/meta.json`);
    for (const op of m.parameters.operations) {
      mkdirSync(`${dest}/${op}`, { recursive: true });
      copyFileSync(`${src}/${op}/summary.json`, `${dest}/${op}/summary.json`);
    }
  }
}
JS
node scripts/performance/kit/report.mjs scripts/performance/results/exp2-analysis/map-fixed-v020-rate-10
```

Repetir report.mjs por grupo/modelo/operación. Si faltan repeticiones o hay
repeticiones duplicadas/params incompatibles, conservar el rechazo y corregir
el conjunto de evidencias, nunca editar meta para forzar comparabilidad.

## 7. Análisis y cierre

Solo CLI de block2/kit **del tag**, según
[ANALYSIS.md](../../../../../scripts/performance/block2/ANALYSIS.md).
Cada repetición tiene su carpeta UTC-rN. Elegir `RUN` real:

```bash
OPERATION=incident_map  # create_incident para altas
RUN=scripts/performance/results/exp2-capacity/map-closed-v020/REEMPLAZAR_POR_UTC-r1
node scripts/performance/block2/kit-samples-cli.mjs --samples "$RUN/$OPERATION/samples.json.gz" --config "$RUN/meta.json" > "$RUN/windows.json"
node scripts/performance/block2/kit-results-cli.mjs run --operation "$OPERATION" --scenario capacity_1_measure --meta "$RUN/meta.json" --summary "$RUN/$OPERATION/summary.json"
```

Escenarios de `meta.parameters.capacity.levels`: no todos son `capacity_1_measure`
(el fijo usa `capacity_0_measure`). Repetir por escenario y repetición. El índice
`niveles.json` y `kit-results-cli.mjs capacity --operation ... --input niveles.json`
siguen ANALYSIS.md. Tabla global del kit y análisis por nivel son salidas distintas.

Presentar p50/p95/p99, peticiones/s, error HTTP, checks y descartes por operación,
modelo, nivel y repetición. Mediana [mín–máx] y valores individuales, nunca media
de percentiles. Descartes = iteraciones no iniciadas, no errores HTTP. Separar
primer punto K, confirmación ≥2/3 y máximo ensayado que cumple todos los SLO en
las tres repeticiones. Sin baseline/ventanas/muestras/contadores: «no verificable».

Capturas Grafana con UTC/condición/repetición/nivel: CPU/memoria/GC, Hikari,
PostgreSQL y trabajo pendiente contexto/duplicados/outbox. Scrapes 15 s no se
interpolan a ventanas k6 de 10 s. Sustentan hipótesis, no causalidad demostrada.
No comparar cifras absolutas de exp1 en otra máquina. Conservar evidencia antes
de volver al stack de desarrollo.
