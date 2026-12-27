# Continuar desde los dos pilotos del 19/12 · Windows / Git Bash

**Actualización final:** seis pilotos completados, incluido creciente
20261227T231342Z-r1. Los comandos inferiores son históricos, no tareas pendientes.
Ver [balance](pilot-20261227.md) y [protocolo oficial](CAMPANA-OFICIAL-WINDOWS.md).

**Actualización 27/12:** piloto de mapa 160/320/640 ya ejecutado; ver
[resultados preliminares](pilot-20261227.md). No repetir automáticamente.
El cerrado de altas también está completado (20261227T225756Z-r1), sin repetir.
Solo queda el piloto creciente; recursos ya aprobados, con guardas del generador.
Las tasas oficiales siguen por acordar con Nacho por la censura de VUs.

# Paso previo obligatorio

Antes de cualquier runner, seguir el respaldo/aislamiento de fotografías y la
verificación v2 de [POOL-Y-VOLUMEN-WINDOWS.md](POOL-Y-VOLUMEN-WINDOWS.md).
Mantener su COMPOSE_FILE de tres archivos; los exports inferiores ya incluyen
el aislamiento y comprueban que exista.
El pool está entregado; recursos de cerrado/creciente aprobados por Nacho el
27/12. Reanudar con POOL-Y-VOLUMEN-WINDOWS.md, apartado 0.

#370/#238. Nacho aprobó el 24/12 la metodología y propuso explorar
160/320/640 iteraciones/s. **Es un piloto, no la campaña oficial.** Se mantienen
v0.2.0/0caed20e, dataset v2 de 10.000, HS256, kit 1.0.0, cuotas y resultados previos.
No se vuelve a crear el worktree ni se regenera la base. No se toca main,
v0.2.1, scripts del kit o código de develop en el checkout congelado.

## Viabilidad y límites

El adaptador del tag acepta esas tasas con `preAllocatedVUs=maxVUs=10`; sigue
usando las 10 cuentas OPERATOR distintas. La entrada exploratoria está separada
de los diez perfiles originales: no convierte esas tasas en oficiales.

| Tasa ofrecida | Presupuesto VU | Tiempo medio máximo de iteración compatible con ese presupuesto, sin margen |
|---|---:|---:|
| 160/s | 10 | 62,5 ms |
| 320/s | 10 | 31,25 ms |
| 640/s | 10 | 15,625 ms |

Son cotas de presupuesto (VU/tasa), **no predicciones** de latencia/capacidad.
La duración media de iteración incluye todo el trabajo del VU; no sustituirla
por p95 de HTTP ni extrapolar desde los máximos CPU del CSV. Si no alcanza el
presupuesto, habrá descartes aunque k6 no sature CPU. Conservar evidencia de
VUs, duración, descartes, CPU/RAM k6 y servidor antes de atribuir una causa.
No aumentar VUs/cuentas ni reducir SLO para conseguir una conclusión.

## 1. Abrir el worktree congelado existente

Abrir Git Bash **dentro de urbanpulse-exp2-v020**, el mismo de los pilotos.
No cambiar de rama. Recuperar solo el JSON de la rama de preparación:

```bash
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
test -z "$(git status --porcelain)"
git fetch origin docs/exp2-frozen-campaign
mkdir -p scripts/performance/exp2-capacity/exploratory
git show FETCH_HEAD:docs/specs/search/009-capacidad-picos/campaign-v020/exploratory/map-ramping-160-320-640.json > scripts/performance/exp2-capacity/exploratory/map-ramping-160-320-640.json
test -z "$(git status --porcelain)"
test -f scripts/performance/exp2-capacity/resources.compose.yml
```

Si falla una comprobación, parar y revisar, sin reset/borrado. No copiar fuentes
ni hacer pull de develop. No repetir el renombrado de contenedores antiguos.

## 2. Recuperar el entorno de la campaña, sin tocar datos anteriores

En la misma terminal, conservar los valores de la sesión previa o repetir las
cuotas declaradas. Reutilizar `JWT_SECRET` privado si sigue definido; si se perdió
la terminal, el valor nuevo solo se aplicará cuando el runner recree su backend
antes del login de carga. No imprimirlo ni cambiar a RS256.

```bash
export COMPOSE_PROJECT_NAME=urbanpulse-exp2-v020
export COMPOSE_PATH_SEPARATOR='|'
test -f scripts/performance/exp2-capacity/photos.compose.yml
export COMPOSE_FILE='docker-compose.yml|scripts/performance/exp2-capacity/resources.compose.yml|scripts/performance/exp2-capacity/photos.compose.yml'
export MSYS_NO_PATHCONV=1
export EXP2_BACKEND_CPUS=2 EXP2_BACKEND_MEMORY=2147483648
export EXP2_POSTGRES_CPUS=2 EXP2_POSTGRES_MEMORY=2147483648
export EXP2_K6_CPUS=2 EXP2_K6_MEMORY=1610612736
export ACCOUNTS=volume
export URBANPULSE_CONTEXT_IMPORT_ENABLED=false
export SIZE=10000
if [[ -z "${JWT_SECRET:-}" ]]; then export JWT_SECRET="$(openssl rand -base64 48)"; fi
docker inspect urbanpulse-db --format '{{ index .Config.Labels "com.docker.compose.project" }}'
docker inspect urbanpulse-backend --format '{{ index .Config.Labels "com.docker.compose.project" }}'
```

Esas etiquetas deben pertenecer a `urbanpulse-exp2-v020`. Si aparece el stack de
etapa 4 u otra instalación, no seguir ni renombrarlo a ciegas: detenerlo/preservarlo
como indica COMMANDS.md y volver al stack congelado. No levantar ambos a la vez.

La referencia existente debe seguir siendo la misma, sin regenerarla:

```bash
docker compose --profile app --profile observability --profile loadtest config --quiet
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
DATASET_FP="$(docker compose exec -T postgres psql -U "${DB_USER:-urbanpulse}" -d urbanpulse_ref_10000 -Atc 'select fingerprint from dataset_info')"
test "$DATASET_FP" = 8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f
```

Revisar el resultado de cada comando antes de continuar. Si el stack congelado
estaba parado, arrancar sus servicios existentes (postgres/mailpit y observación)
con el mismo Compose/cuotas; conservar la contraseña privada previa de Grafana.
No reemplazarla ni recrear volúmenes. No ejecutar `mvnw clean` ni `generate`:
los datos ya existen. El wrapper CMD documentado solo hacía falta al generarlos.

## 3. Monitor y una repetición exploratoria

Arrancar el monitor CSV de [COMMANDS.md](COMMANDS.md#ensayo-ya-realizado-y-pilotos-que-faltan)
en una segunda ventana **antes** del runner, con un archivo nuevo (timestamp).
Conservar los CSV y carpetas de los dos pilotos anteriores. En la primera:

```bash
PROFILE=scripts/performance/exp2-capacity/exploratory/map-ramping-160-320-640.json
CONDITION=pilot-map-ramping-160-320-640-v020
node scripts/performance/block2/capacity-config.mjs "$PROFILE" --condition "$CONDITION" > scripts/performance/exp2-capacity/operations.json &&
  scripts/performance/run.sh exp2-capacity 1 --condition "$CONDITION" --size "$SIZE" &&
  node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDITION"
```

El runner restaura antes de medir. La carga prevista es **470 s (7 min 50 s)**
con warmup/márgenes; el tiempo real añade preparación/reposo. No son resultados
predichos ni un plazo garantizado. Vigilar CPU/RAM k6 y errores de exportación;
si el generador llega a su guardia o hay OOM, invalidar el ensayo, conservar
archivos y revisar antes de subir más. Un fallo de SLO no es un fallo técnico:
el runner conserva ese resultado y no lo hace pasar artificialmente.

## 4. Qué devolver y cómo decidir lo siguiente

- Resumen por meseta, identificando scenario y sus 120 s: p50/p95/p99, número,
  throughput, errores, checks y descartes. No usar el summary global para niveles.
- meta/summary saneados tras privacy, CSV y marcas UTC; máximo observado dentro
  de presencia k6 separado de arranque. Guardar evidencia fuera de Git.
- Si 160 ya degrada/incumple, acotar entre los rangos ya observados y 160 antes
  de fijar la campaña; no afirmar que el primer punto real sea 160.
- Si solo aparecen descartes con el límite de 10 VUs, informar censura y su
  contexto; no declarar automáticamente capacidad máxima del servidor.
- Si 640 no alcanza saturación, informar el rango ensayado y coordinar siguiente
  paso con Nacho. No continuar duplicando indefinidamente ni tocar el tag.

Este piloto no completa K/variabilidad oficiales ni permite tomar los dos
pilotos anteriores como repeticiones de su perfil distinto. Las cargas finales
se fijan **después** del preflight y antes de ≥3 repeticiones comparables.

## Altas grandes y campaña oficial: pendientes

José confirmó N10000/v2 y entregó el pool de 43750 y su prefijo de 10000.
Hashes y aceptación de perfiles comprobados; [ficha del pool](pool-20261226.md).
La geometría por círculos no está contrastada con el municipio; Nacho acepta
esa limitación explícita para capacidad, sin certificar cobertura geográfica.

Con RAM ampliada ya aprobada por Nacho: pilotos cerrado y creciente con el pool completo,
monitorizando su coste por VU y el trabajo asíncrono. No fabricar puntos ni reducir
el archivo del piloto para ocultar presión de memoria. Las instrucciones de
POOL-Y-VOLUMEN-WINDOWS.md son la continuación vigente. Para subir VUs de mapa
sigue pendiente la decisión explícita de versión descrita en su apartado 6.

No arrancar todavía la campaña oficial ni mezclar tasas 160/320/640 con las
configuraciones 10/20/40 de otra repetición. Para #389, la medición final es de
Nacho y necesita otra etiqueta con todos los servicios activos; no es Exp2 ni
se copia su código en v0.2.0.
