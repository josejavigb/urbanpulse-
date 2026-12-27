# Continuar con el pool recibido · Git Bash / Docker Desktop

**Los seis pilotos están completados.** No volver a ejecutar los bloques de
pilotos por leer esta guía. Resultados en [registro preliminar](pilot-20261227.md);
siguiente paso en [campaña oficial](CAMPANA-OFICIAL-WINDOWS.md), pendiente de
cerrar con Nacho perfiles/versionado y protocolo. Se conserva esta preparación
para verificar referencia/aislamiento y reproducibilidad, sin regenerar nada.

**Actualización 27/12:** Juanjo completó respaldo/aislamiento, verificaciones y
los pilotos fijo y cerrado de altas; ver [evidencia preliminar](pilot-20261227.md).
Los comandos se conservan para reproducibilidad, no para repetir lo ya hecho.
Nacho aprobó el 27/12 k6 4 GiB/2 CPU y VM WSL2 10 GiB para cerrado y
creciente, con guardas de OOM/swap/generador. Se pueden ejecutar esos dos
pilotos tras aplicar y comprobar las cuotas; el cerrado ya está completado
(run 20261227T225756Z-r1), no repetirlo. Solo queda ejecutar el creciente.

#238/#370. **Pilotos, no resultados oficiales.** Usar el worktree congelado
existente, v0.2.0/0caed20e, dataset v2, HS256, kit 1.0.0. No generar plantillas
desde develop: #353 ya usa v3. No ejecutar el `generate` del LEEME adjunto:
describe procedencia; el pool y la referencia ya existen.

## 0. Reanudar en el ordenador ya preparado (sin repetir respaldo ni pilotos)

Los bloques 1–3 documentan la preparación ya completada por Juanjo. **No repetir
respaldo, aislamiento, generación de referencia ni pilotos fijo/cerrado.** Ajustar WSL2
con el procedimiento del bloque 5 y volver al worktree congelado existente en
Git Bash. No cambiar .env ni contraseñas de los servicios ya configurados.

```bash
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
export MSYS_NO_PATHCONV=1 COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020
export COMPOSE_PATH_SEPARATOR='|'
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml|scripts/performance/exp2-capacity/photos.compose.yml'
export EXP2_BACKEND_CPUS=2 EXP2_BACKEND_MEMORY=2147483648
export EXP2_POSTGRES_CPUS=2 EXP2_POSTGRES_MEMORY=2147483648
export EXP2_K6_CPUS=2 EXP2_K6_MEMORY=4294967296
export ACCOUNTS=volume SIZE=10000 URBANPULSE_CONTEXT_IMPORT_ENABLED=false
export VOLUME_WORK_DB=urbanpulse_bench VOLUME_DB_SERVICE=postgres
test "$(docker inspect urbanpulse-backend --format '{{ index .Config.Labels "com.docker.compose.project" }}')" = urbanpulse-exp2-v020
set +x
export JWT_SECRET="$(docker inspect urbanpulse-backend --format '{{json .Config.Env}}' | node -e 'let s="";process.stdin.on("data",x=>s+=x);process.stdin.on("end",()=>{const v=JSON.parse(s).find(x=>x.startsWith("JWT_SECRET="));if(!v)process.exit(1);process.stdout.write(v.slice(11));});')"
test -n "$JWT_SECRET"
test -f scripts/performance/exp2-capacity/photos.compose.yml
test "$(docker volume inspect urbanpulse_exp2_v020_photos --format '{{index .Labels "urbanpulse.purpose"}}')" = exp2-v020
docker compose --profile app --profile observability --profile loadtest config --quiet
docker info --format 'CPUs={{.NCPU}} RAMbytes={{.MemTotal}}'
docker inspect urbanpulse-backend urbanpulse-db --format '{{.Name}} NanoCpus={{.HostConfig.NanoCpus}} CpuQuota={{.HostConfig.CpuQuota}} CpuPeriod={{.HostConfig.CpuPeriod}} Memory={{.HostConfig.Memory}} OOM={{.State.OOMKilled}}'
test "$(docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Name}}{{end}}{{end}}')" = urbanpulse_exp2_v020_photos
printf '%s  %s\n' 49d8611eb6a672ab72f6c3ba1fd419c44ce5de3da0d3843cde7b81b3b490e00c scripts/performance/exp2-capacity/pool-43750.json | sha256sum --check
docker compose --profile app --profile observability start postgres mailpit prometheus grafana postgres-exporter
```

La asignación anterior recupera el JWT_SECRET del backend ya existente sin
mostrarlo; run.sh exige exportarlo incluso si Compose lo lee desde .env. No
ejecutar con trazas de shell ni publicar la variable. No se genera otra clave.
`start` reanuda los contenedores existentes tras reiniciar Docker conservando
su configuración privada; no recrea backend ni volúmenes. Si no existen o el
proyecto no coincide, parar e identificar la instalación antes de continuar.

Esperado: 8 CPU y RAM real próxima al límite WSL de 10 GiB (no necesariamente
10 GiB íntegros); backend/PG 2 CPU y 2147483648 bytes RAM cada uno. NanoCpus
2000000000 indica 2 CPU incluso si CpuQuota=0; en otro formato dividir
CpuQuota/CpuPeriod si ambos son positivos. No deducir cuota efectiva del CSV.
El backend observado antes a 242 % exige conservar esta inspección junto al
meta, no descartar el pico ni afirmar que tiene otra cuota sin comprobarlo.

Durante k6, en **otra terminal Git Bash con MSYS_NO_PATHCONV=1**, capturar el
CSV como en COMMANDS.md y comprobar el contenedor temporal (el runner usa --rm):

```bash
K6_ID="$(docker ps --filter label=com.docker.compose.service=k6 --format '{{.ID}}')"
test -n "$K6_ID"
docker inspect "$K6_ID" --format '{{.Name}} NanoCpus={{.HostConfig.NanoCpus}} CpuQuota={{.HostConfig.CpuQuota}} CpuPeriod={{.HostConfig.CpuPeriod}} Memory={{.HostConfig.Memory}} OOM={{.State.OOMKilled}}'
wsl.exe -e sh -c 'free -m; vmstat 1 5'
```

Esperado k6: 2 CPU y **4294967296 bytes**. Comprobar también RAM/CPU y procesos
en Docker Desktop/Administrador de tareas; swap ocupado no prueba intercambio
sostenido: mirar si/so en vmstat durante carga. Si hay varios k6, identificar
el de este proyecto antes de inspeccionar. Si OOM, swap sostenido o generador
limitado, detener el piloto, conservar artefactos y comunicarlo; no recortar
pool o parchear el tag. Los metadatos declarados no sustituyen docker inspect.
Repetir bloque 4 antes del piloto creciente, único pendiente del apartado 5,
con CSV distinto. Dura unos 470 s más arranque/reposo. No repetir cerrado,
carga fija ni mapa 160/320/640 ya hechos. El cerrado alcanzó 2,933 GiB de
k6 y cinco picos CPU ≥160 %; el creciente preasigna 50 VUs, así que vigilar
arranque y mesetas sin asumir idéntico consumo ni ausencia de swap por el CSV.

## 1. Respaldo antes de cualquier runner

Abrir Git Bash en el worktree v0.2.0. Ejecutar por bloques; **si un comando o
comprobación falla, parar**, sin continuar a restore/runner. No hacer reset,
prune, `down -v`, Factory Reset ni mover Docker/PostgreSQL a E:.

```bash
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
export MSYS_NO_PATHCONV=1
docker inspect urbanpulse-backend --format '{{ index .Config.Labels "com.docker.compose.project" }}'
docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Type}}|{{.Name}}|{{.Source}}{{end}}{{end}}'
```

Confirmar que es el backend de medición (`urbanpulse-exp2-v020`), no etapa 4.
El montaje del tag es un volumen nombrado; si aparece `bind`, parar y respaldar
su carpeta de origen mediante copia de solo lectura antes de adaptar los pasos.
No pasar una ruta bind como nombre de volumen.

```bash
ATTACHMENTS_VOLUME="$(docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Name}}{{end}}{{end}}')"
test -n "$ATTACHMENTS_VOLUME"
docker volume inspect "$ATTACHMENTS_VOLUME" --format '{{.Name}}'
docker ps -a --filter "volume=$ATTACHMENTS_VOLUME" --format '{{.Names}} {{.Status}}'
docker stop urbanpulse-backend
docker ps --filter "volume=$ATTACHMENTS_VOLUME" --format '{{.Names}}'
```

Cerrar la aplicación. Si la última consulta muestra otro backend que también
escribe ese volumen, identificarlo y detenerlo antes del respaldo. No detener
contenedores desconocidos a ciegas; deben quedar cero escritores activos.

```bash
test -z "$(docker ps --filter "volume=$ATTACHMENTS_VOLUME" --format '{{.Names}}')"
BACKUP_DIR="/e/UrbanPulse-backups/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$BACKUP_DIR"
test ! -e "$BACKUP_DIR/attachments.tar"
printf '%s\n' "$ATTACHMENTS_VOLUME" > "$BACKUP_DIR/attachment-volume-name.txt"
docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Type}}|{{.Name}}|{{.Source}}{{end}}{{end}}' > "$BACKUP_DIR/attachment-mount.txt"
docker run --rm --mount "type=volume,source=$ATTACHMENTS_VOLUME,target=/source,readonly" --mount "type=bind,source=$(cygpath -aw "$BACKUP_DIR"),target=/backup" --entrypoint sh postgres:16 -c 'set -e; du -sk /source; tar -cpf /backup/attachments.tar -C /source .; tar -tf /backup/attachments.tar > /backup/attachment-files.txt'
sha256sum "$BACKUP_DIR/attachments.tar" > "$BACKUP_DIR/attachments.tar.sha256"
sha256sum --check "$BACKUP_DIR/attachments.tar.sha256"
```

El tar/listado/hash conserva los binarios y verifica que el archivo se lee;
no demuestra por sí solo restauración de toda la aplicación. Sus metadatos
siguen en PostgreSQL: conservar además un dump privado del servidor correcto.
Para el PostgreSQL actual identificado como `urbanpulse-db`:

```bash
docker exec urbanpulse-db pg_dumpall -U "${DB_USER:-urbanpulse}" > "$BACKUP_DIR/postgres-all.sql"
test -s "$BACKUP_DIR/postgres-all.sql"
sha256sum "$BACKUP_DIR/postgres-all.sql" > "$BACKUP_DIR/postgres-all.sql.sha256"
```

Si las fotos antiguas pertenecen al PostgreSQL renombrado, también necesita su
dump con nombre/usuario previamente identificados; el anterior solo cubre el
servidor actual. Dumps y fotos son privados, **fuera de Git**. Ningún comando
anterior cambia el origen ni restaura una base.

## 2. Aislar el volumen antes de arrancar otra vez

La limpieza del tag puede borrar ficheros sin fila en urbanpulse_bench; el
runner reutiliza el montaje del backend. La solución aquí es un volumen de
pruebas exclusivo, no cambiar/desactivar la conciliación ni parchear run.sh.

Copiar la configuración de recursos ya existente y añadir este override local:

```bash
mkdir -p scripts/performance/exp2-capacity
cat > scripts/performance/exp2-capacity/photos.compose.yml <<'YAML'
services:
  backend:
    volumes:
      - exp2_photos:/data/attachments
volumes:
  exp2_photos:
    external: true
    name: urbanpulse_exp2_v020_photos
YAML
if docker volume inspect urbanpulse_exp2_v020_photos > /dev/null 2>&1; then
  test "$(docker volume inspect urbanpulse_exp2_v020_photos --format '{{index .Labels "urbanpulse.purpose"}}')" = exp2-v020
else
  docker volume create --label urbanpulse.purpose=exp2-v020 urbanpulse_exp2_v020_photos
fi
test "$ATTACHMENTS_VOLUME" != urbanpulse_exp2_v020_photos
export COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020
export COMPOSE_PATH_SEPARATOR='|'
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml|scripts/performance/exp2-capacity/photos.compose.yml'
export EXP2_BACKEND_CPUS=2 EXP2_BACKEND_MEMORY=2147483648
export EXP2_POSTGRES_CPUS=2 EXP2_POSTGRES_MEMORY=2147483648
export EXP2_K6_CPUS=2 EXP2_K6_MEMORY=1610612736
export ACCOUNTS=volume SIZE=10000 URBANPULSE_CONTEXT_IMPORT_ENABLED=false
export VOLUME_WORK_DB=urbanpulse_bench VOLUME_DB_SERVICE=postgres
if [[ -z "${JWT_SECRET:-}" ]]; then export JWT_SECRET="$(openssl rand -base64 48)"; fi
docker compose --profile app --profile observability --profile loadtest config --quiet
docker compose --profile app create --no-build backend
test "$(docker inspect urbanpulse-backend --format '{{range .Mounts}}{{if eq .Destination "/data/attachments"}}{{.Name}}{{end}}{{end}}')" = urbanpulse_exp2_v020_photos
test -z "$(git status --porcelain)"
```

Compose fusiona los montajes por destino: el nuevo `/data/attachments` sustituye
al anterior. El `create` prepara el contenedor parado para inspeccionarlo, no
ejecuta su tarea de limpieza. El volumen original queda conservado y sin montar.
**Conservar COMPOSE_FILE en cada terminal de ejecución**: abrir otra y omitir
el override volvería a montar el volumen anterior. No usar `up backend` con el
Compose base al terminar; tampoco restaurar el montaje viejo mientras el backend
apunta a urbanpulse_bench. Detener backend primero y conservar el respaldo.

## 3. Copiar el pool original sin reserializarlo

Guardar el ZIP de José en E: o Descargas. Extraerlo con el explorador a una
carpeta nueva en E: (Extraer todo). Conservar el ZIP y LEEME originales. En Git
Bash indicar la ruta real de esa carpeta, en formato `/e/...` o `/c/...`:

```bash
read -r -p 'Carpeta donde extrajiste el ZIP (ruta Git Bash): ' POOL_DIR
test -f "$POOL_DIR/samples.json"
test -f "$POOL_DIR/samples-10000.json"
printf '%s  %s\n' 49d8611eb6a672ab72f6c3ba1fd419c44ce5de3da0d3843cde7b81b3b490e00c "$POOL_DIR/samples.json" 07772a87c415a28741c75a9893ec416a4f15a9ee7868186b0ad24b1725c3c2de "$POOL_DIR/samples-10000.json" | sha256sum --check
cp "$POOL_DIR/samples.json" scripts/performance/exp2-capacity/pool-43750.json
cp "$POOL_DIR/samples-10000.json" scripts/performance/exp2-capacity/samples-10000.json
```

No abrir/guardar con un editor. Se han contrastado los dos hashes, tamaños,
ids/coordenadas únicos y prefijo exacto. Los cinco perfiles los aceptan; la huella
del adaptador coincide con la original en estos archivos. La distribución y
porcentajes previstos de duplicados proceden de José, no de mediciones nuevas:
[ficha del pool](pool-20261226.md).

## 4. Referencia v2 antes de CADA piloto/repetición

En esta misma terminal, no ejecutar generate ni usar scripts de develop.
Conservar la base existente; estos comandos solo verifican/leen la referencia:

```bash
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
REFERENCE_FP="$(docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_ref_10000 -Atc "select fingerprint from dataset_info where size=10000 and seed=42 and reference_date='2026-11-01'::date and script_version::text='2' and verified_at is not null")"
test "$REFERENCE_FP" = 8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f
docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_ref_10000 -Atc 'select count(*) from incidents'
```

La última cuenta debe ser 10000. Guardar esta evidencia junto a cada ejecución;
es la cuenta de la referencia que el runner restaura, no una captura del bench
después de su restore interno. Si falla la huella, parar y recuperar el respaldo;
no reparar la referencia regenerándola. No usar la plantilla v3 de develop.

## 5. Qué pilotos se pueden ejecutar

Primero arrancar los servicios ya conocidos de observación con sus credenciales
privadas previas, el mismo Compose/override y el monitor CSV de COMMANDS.md.
No volver a renombrar contenedores antiguos ni regenerar el dataset.

### Altas fija 10/s, pool de 10000, cuota actual de 1,5 GiB

Preflight de seguridad y huella completado, monitor activo. Este piloto acotado
no requiere aceptar la ampliación RAM; el consumo comunicado por José para
10000 muestras es 0,7 GiB en su máquina, no garantía para esta.

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/create-fixed.json
CONDITION=pilot-create-fixed-pool10k-v020
cp scripts/performance/exp2-capacity/samples-10000.json scripts/performance/exp2-capacity/samples.json
node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples-10000.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json &&
  scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size 10000 &&
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_bench -c 'select count(*) as incidents from incidents; select count(*) as candidates from duplicate_candidates;'
```

Registrar cuentas finales inmediata y tras reposo de las tareas asíncronas con
el kit; el crecimiento incluye calentamiento/grace/preparación, no solo muestras
de las mesetas. El estado inicial es el de la referencia verificada/restaurada;
si se necesita captura directa del bench antes de k6, hacer restore manual con
backend parado, contar, y dejar que el runner repita la misma restauración. No
añadir un hook a run.sh ni presentar la cuenta anterior al restore como inicial.

### Cerrado y creciente: recursos aprobados el 27/12, comprobar antes de ejecutar

José midió 3,1 GiB con 43750/50 VUs: el límite anterior de 1,5 GiB no sirve.
Acuerdo de Nacho: k6 **4 GiB**, 2 CPU; backend y PostgreSQL sin cambios.
La suma de cuotas RAM pasa de 6,625 a **9,125 GiB** con observabilidad. Docker
nominal 10 GiB deja menos de 0,875 GiB de margen real; verificar MemTotal, kernel,
motor y presión del host. En un PC de 15,94 GiB quedan nominalmente 5,94 para
Windows/resto de aplicaciones. No se garantiza viabilidad por aritmética.

**El visto bueno de Nacho ya está recibido.** Guardar el trabajo de todas las sesiones
WSL y salir de Docker Desktop desde su icono de la bandeja (Quit). En
PowerShell 5.1, fuera de Ubuntu:

```powershell
$config = Join-Path $env:USERPROFILE '.wslconfig'
if (Test-Path $config) { Copy-Item $config ($config + '.backup-' + (Get-Date -Format yyyyMMddTHHmmss)) }
notepad.exe $config
```

Con motor WSL2, editar la sección existente `[wsl2]` (no duplicarla) para
`memory=10GB` y `processors=8`, conservando las demás opciones/swap. Si no existe,
crear esa sección. No sobrescribir otras secciones. Después, con todo guardado:

```powershell
wsl --shutdown
```

Reabrir Docker Desktop, esperar que esté listo y volver a Git Bash al mismo
worktree. Repetir exports del bloque 2 **sin arrancar el volumen antiguo** y:

```bash
export EXP2_K6_MEMORY=4294967296
docker info --format 'CPUs={{.NCPU}} RAMbytes={{.MemTotal}}'
docker compose --profile app --profile observability --profile loadtest config --quiet
powershell.exe -NoProfile -Command 'Get-CimInstance Win32_OperatingSystem | Select-Object TotalVisibleMemorySize,FreePhysicalMemory'
```

Registrar RAM real y cuotas en meta, no el límite anterior. Cerrar aplicaciones
prescindibles; vigilar OOM, swap/presión del host, CPU/RAM k6 durante todo el
ensayo. Si el generador queda limitado, invalidar por censura del generador,
conservar artefactos y revisar recursos antes de continuar. No subirlos a ciegas.

Después de repetir el bloque 4 y comprobar las cuotas con el apartado 0,
monitor activo, ejecutar **solo el creciente**. El bloque cerrado siguiente se
conserva como referencia reproducible: **ya ejecutado, no repetir**.

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/create-closed.json
CONDITION=pilot-create-closed-pool43750-k6-4g-v020
test "$EXP2_K6_MEMORY" = 4294967296
cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp2-capacity/samples.json
node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json &&
  scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size 10000 &&
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

El cerrado ya terminó con base 21129 y 7979 filas de candidatos. No continuar
sobre ese bench: verificar la referencia v2 y dejar que el runner restaure
10000 antes del creciente. Iniciar un CSV nuevo y ejecutar este bloque:

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/create-ramping.json
CONDITION=pilot-create-ramping-pool43750-k6-4g-v020
test "$EXP2_K6_MEMORY" = 4294967296
cp scripts/performance/exp2-capacity/pool-43750.json scripts/performance/exp2-capacity/samples.json
node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json &&
  scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size 10000 &&
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

El horizonte de cerrado/creciente es 470 s y el del fijo 160 s, incluyendo
calentamiento y márgenes de los escenarios; se añade arranque y reposo. No son
tres repeticiones oficiales. El mapa 160/320/640 sigue
en CONTINUAR-PILOTOS.md: añadirle siempre aislamiento y huella de esta guía.
Conservar los dos pilotos del 19/12 y sus cuotas originales; cambios de RAM/VM
son condiciones nuevas registradas, no repeticiones comparables de aquellos.

## 6. Mapa: compartir cuentas necesita una decisión de versión

Nacho confirma que un JWT sin estado permite compartir las diez cuentas.
Pero la referencia **v0.2.0** tiene dos restricciones comprobadas:

1. `block2/kit-execution.mjs::capacityExecution` rechaza budget > 10 para mapa.
2. `block2/capacity.js::setup` solicita `binding.budget` operadores a accountSet;
   quitar solo la protección intentaría autenticar cuentas inexistentes.

`kit/auth.js::tokenFor` ya distribuye tokens por módulo de la lista mediante
accountFor. Por tanto el cambio mínimo versionado necesitaría separar presupuesto
VU de número de cuentas en el adaptador/setup y probarlo; no cambiar JWT/backend
ni fabricar cuentas. **No se ha implementado** ni se puede activar solo con JSON.

Solicitado a Nacho: acordar explícitamente si Exp2 conserva v0.2.0/kit 1.0.0 con
10 VUs y declara censura, o autoriza una referencia nueva del script/kit con la
misma aplicación/dataset, comparación de línea base e informe del cambio. Hasta
resolverlo no subir maxVUs, copiar kit 1.1.0 ni SharedArray al worktree congelado.
La propuesta de SharedArray de Nacho corresponde a v0.2.1, no a parchear v0.2.0.
Los resultados previos y sus cuotas permanecen intactos. Tasas oficiales aún
por cerrar después de separar esta censura del comportamiento del servidor.
