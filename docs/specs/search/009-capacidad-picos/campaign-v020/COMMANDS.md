# Campaña de capacidad en el ordenador del responsable

Exp2 (#238), acuerdo #369. **Sin resultados oficiales todavía.** Todas las
condiciones y al menos tres repeticiones se ejecutan en el mismo ordenador de
Juanjo. Exp1 también usa v0.2.0, pero sus valores absolutos de otro ordenador no
son la referencia de degradación de exp2. Exp3/exp4 quedan fuera de esta guía.

## Qué está fijado y qué falta

- Código: `v0.2.0`, SHA `0caed20e6d7322adeb5eec5608a46eb3f54c324b`.
- Datos: scriptVersion 2 del tag, propuesta de tamaño 10.000, semilla 42 y fecha
  de referencia 2026-11-01. José confirma la referencia y el pool de escrituras.
- Autenticación: **HS256 y JWT_SECRET**, kit 1.0.0 y SLO 2026-12-08 del tag.
  No copiar run.sh, código RS256, v3 ni migraciones desde develop.
- `profiles/*.json` son seis **propuestas de ensayo preliminar**, no perfiles
  oficiales aprobados. Modelos cerrado, llegada fija y llegada creciente para
  mapa OPERATOR y altas CITIZEN. Se ejecuta una operación por condición.
- Cerrado: pacing 1 s, rampas de 15 s y mesetas de 120 s; hasta 10 VUs de mapa
  y 50 de altas. Abierto: propuesta fija de 10/s o mesetas 10/20/40/80/s,
  con esos mismos presupuestos máximos. Calentamiento 30 s; gracefulStop 5 s.
- Esos presupuestos son límites de las cuentas del dataset, no capacidad del
  servidor. Si faltan VUs al subir la tasa, registrar la censura del generador;
  no compartir cuentas ni modificar el tag para obtener otra conclusión.
- Faltan inventario, límites de recursos, tasas/duraciones finales tras el ensayo
  local, K/tolerancia de degradación con Nacho y pool representativo con José.
  No lanzar la campaña oficial hasta registrar esos acuerdos.

## Inventario previo, sin arrancar cargas

Ejecutar en el ordenador de medida y guardar la salida fuera de Git:

```bash
node -e 'const o=require("node:os");console.log(JSON.stringify({os:o.type(),release:o.release(),arch:o.arch(),cpu:o.cpus()[0]?.model,logicalThreads:o.cpus().length,ramBytes:o.totalmem()},null,2))'
docker info --format 'Docker CPU={{.NCPU}} RAM={{.MemTotal}} SO={{.OperatingSystem}}'
docker version --format '{{.Server.Version}}'
docker compose version
```

Completar núcleos físicos, tipo/capacidad de disco y recursos de Docker/WSL2.
En PowerShell: `Get-CimInstance Win32_Processor | Select-Object Name,NumberOfCores,NumberOfLogicalProcessors`
y `Get-PhysicalDisk | Select-Object MediaType,Size`. En Linux usar `lscpu` y
`lsblk -d -o ROTA,SIZE,TYPE`; en macOS, Información del Sistema. No publicar
nombres de usuario, números de serie, hostname ni archivos de configuración personales.

La plantilla `resources.compose.yml` requiere cuotas CPU y memoria explícitas
para backend, PostgreSQL y k6; no impone valores sin conocer la máquina.
La suma debe dejar margen al SO y a la telemetría. Registrar y justificar los
servicios sin cuota (Prometheus, Grafana, exportador y Mailpit), vigilar su coste
y mantenerlo constante entre condiciones. No variar Hikari/JVM/ejecutores/índices.
El kit registra las cuotas efectivas de backend, PostgreSQL y k6 en meta.json.

## Separar el checkout y los datos de etapa 4

Primero detener el stack de desarrollo sin borrar sus volúmenes. Los nombres
fijos de contenedor y los puertos del Compose impiden ejecutarlo a la vez que
la campaña, aunque se usen worktrees distintos. No usar `down -v`.

Desde la raíz del checkout que contiene esta guía:

```bash
EXP2_INPUTS="$(pwd)/docs/specs/search/009-capacidad-picos/campaign-v020"
git worktree add --detach ../urbanpulse-exp2-v020 v0.2.0
cd ../urbanpulse-exp2-v020
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
mkdir -p scripts/performance/exp2-capacity
cp "$EXP2_INPUTS/resources.compose.yml" scripts/performance/exp2-capacity/
cp -R "$EXP2_INPUTS/profiles" scripts/performance/exp2-capacity/
test -z "$(git status --porcelain)"
```

Solo se copian entradas JSON y cuotas a una carpeta ignorada por el tag. Los
scripts ejecutados a continuación son **los del checkout congelado**. Una
versión diferente de kit, esquema, algoritmo JWT o SHA invalida la comparación.

## Recursos y referencia

Definir primero los seis valores acordados: `EXP2_BACKEND_CPUS`,
`EXP2_BACKEND_MEMORY`, `EXP2_POSTGRES_CPUS`, `EXP2_POSTGRES_MEMORY`,
`EXP2_K6_CPUS` y `EXP2_K6_MEMORY` (memoria en formato Compose, por ejemplo `g`/`m`).
La configuración falla si falta alguno. No hay valores oficiales por defecto.

En Bash/Git Bash, con Java 17 y Node 22.22 o superior:

```bash
export COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020
export COMPOSE_PATH_SEPARATOR='|'
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml'
export JWT_SECRET="$(openssl rand -base64 48)"
export GRAFANA_ADMIN_PASSWORD="$(openssl rand -base64 24)"
export ACCOUNTS=volume
export URBANPULSE_CONTEXT_IMPORT_ENABLED=false
# En Git Bash de Windows, antes de invocar Docker:
export MSYS_NO_PATHCONV=1
docker compose --profile app --profile observability --profile loadtest config --quiet
docker compose up -d postgres mailpit
./mvnw clean
node scripts/volume-data/volume.mjs generate --size 10000 --seed 42 --reference-date 2026-11-01
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
docker compose --profile app --profile observability up -d --build backend prometheus grafana postgres-exporter
```

Guardar la huella y `verified_at` de la referencia generada y los límites
efectivos. El script de restauración y el runner son los del tag; no reutilizar
una plantilla v3. No ejecutar otros ensayos, builds ni aplicaciones pesadas a la vez.
Las claves permanecen solo en el entorno local, fuera de perfiles, capturas e informes.

## Ensayo preliminar y ejecución de cada condición

Antes de una campaña oficial, probar los presupuestos en este ordenador, acordar
los parámetros y conservar el perfil final y su huella. Los seis perfiles
incluidos llevan `purpose=pilot-proposal-not-official`; una ejecución de estos
archivos sigue siendo preliminar. No modificar esa marca sin cerrar los acuerdos.

Ejemplo para una condición de mapa, con el perfil ya validado que corresponda:

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/map-fixed.json
CONDITION=map-fixed-10-v020
node scripts/performance/block2/capacity-config.mjs "$PROFILE" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size 10000
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
node scripts/performance/kit/report.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

Para altas, José debe entregar `samples.json` validado en la carpeta ignorada;
no fabricar posiciones ni reutilizar sin validar las de la base precargada:

```bash
PROFILE=scripts/performance/exp2-capacity/profiles/create-fixed.json
CONDITION=create-fixed-10-v020
node scripts/performance/block2/capacity-config.mjs "$PROFILE" scripts/performance/exp2-capacity/samples.json --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDITION" --size 10000
```

Las particiones incluyen calentamiento, rampas, mesetas y margen de parada.
El pool se puede reutilizar entre repeticiones/condiciones **solo porque se
restaura la misma referencia antes de cada una**; nunca entre escenarios de la
misma ejecución. Propuestas de altas: cerrado 91.000 muestras (13×7.000), fijo
2.800 (2×1.400), creciente 90.000 (9×10.000). Son cotas de preparación, no una
distribución representativa certificada. José valida cobertura municipal,
categorías, proximidad/densidad, duplicados esperados y SHA-256 del archivo.

Para cerrado/creciente elegir sus JSON y otra condición. Para tasas fijas
adicionales preparar un JSON por tasa, conservar iguales recursos/duración y
agrupar las tres repeticiones comparables de cada tasa al producir el informe.
No mezclar niveles en un summary global. Las ventanas de 10 s necesitan 100
muestras y complete=true; niveles bajos pueden ser no verificables. El K y la
tolerancia respecto a una baseline local se fijan antes de examinar resultados.

El análisis usa las CLI de `block2` y el kit **de v0.2.0**, según ANALYSIS.md.
Las tablas y capturas oficiales irán al informe cuando se hayan obtenido aquí;
ninguna prueba técnica de otro entorno sustituye esas repeticiones.
