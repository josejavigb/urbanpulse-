# Exp2 · automatización externa para Windows/Git Bash

Refs #238; spec/plan `search/018` aprobados por Juanjo. Esta herramienta no es
otro kit ni otra referencia: llama al **run.sh original de v0.2.1** once veces,
con tres repeticiones por tanda. Primero las cinco tandas de altas y después
las seis de mapa. Usa los perfiles del tag, no los de develop.

**Antes de las cargas:** CI y revisión de Nacho, más un preflight satisfactorio
en el Windows real. Las pruebas sintéticas no acreditan Docker Desktop ni
PowerShell del ordenador de Juanjo. No hace falta repetir la cualificación.

Nacho aprobó el código `910895c6` el31/12, con CI completa verde. Juanjo ya
acreditó el preflight real con `7ff6590e`; los módulos ejecutables de ambos
commits son idénticos. Conservar el commit del worktree de herramientas durante
toda la campaña: esta actualización es solo documental y no exige actualizarlo.

### Exportador PostgreSQL antes de empezar

La revisión de Nacho detecta que el exportador del tag observa `urbanpulse`,
en lugar de `urbanpulse_bench` (#439/#440). Antes del preflight y de las cargas,
desde el worktree **v0.2.1**, con las variables de Compose ya preparadas para
Exp2, recrear solo ese servicio:

```bash
MSYS_NO_PATHCONV=1 DB_NAME=urbanpulse_bench \
docker compose -p urbanpulse-exp2-v020 --profile observability \
  up -d --no-deps --force-recreate postgres-exporter
```

No copiar el runner ni Compose de develop. No recrear PostgreSQL ni el backend.
Esperar60s para series recientes y pasar el preflight antes de `run`.
Registrar esta corrección de observabilidad con las evidencias: no cambia
aplicación, cuotas, Hikari, kit o perfiles; las estadísticas por tabla anteriores
pueden estar vacías y no demuestran ausencia de SQL.

### Bloqueo con PID reutilizado en Windows

Si aparece `LOCK_ACTIVE`, no iniciar otra campaña ni borrar `state.json`.
Cerrar la ejecución anterior y comprobar en el Administrador de tareas que
no quedan el orquestador, su Git Bash ni k6 trabajando. Un PID existente puede
pertenecer a otro proceso después de una interrupción de Windows.
Solo una vez confirmada la ausencia de campaña activa, conservar el bloqueo
original cambiándole el nombre (no borrar evidencias):

```bash
mv /e/UrbanPulse-exp2-v021-auto/campaign.lock \
  "/e/UrbanPulse-exp2-v021-auto/campaign.lock.saved-$(date -u +%Y%m%dT%H%M%SZ)"
```

Usar después `resume` según esta guía. Una tanda interrumpida sigue requiriendo
revisión: retirar un bloqueo obsoleto no la convierte en completa ni autoriza
repetirla automáticamente. Si no puede confirmarse qué proceso trabaja, parar.

## Qué conserva y qué escribe

- v0.2.1 `9934ae72f2fc80cbfef73350340662218c8049c3`, kit 1.1.0, HS256,
  dataset v2 de 10.000/semilla42/2026-11-01 y huella original.
- Cuotas, Hikari, perfiles, .env, fotografías, referencia PostgreSQL y pool de
  José intactos. Solo genera los `operations.json`/`samples.json` ignorados que
  ya usa el runner, mediante el generador del tag.
- Ejecuciones originales donde las deja el runner; una copia verificada por
  tanda en E:, con perfil/configuración, recursos/host/eventos, Prometheus,
  metadatos/summary/gzip originales, privacidad y SQL de r3 para las altas.
- `state.json` y bloqueo exclusivos en E:. No borrar ni editar esos archivos.
  `report.json` aparece cuando están completas las once tandas/33 runId.
- Nunca genera/restaura plantillas nuevas, borra originales, modifica tags,
  ajusta recursos o altera los servicios del microservicio de etapa4.

Se mantienen los seis pilotos y la cualificación fallida como preliminares.
Un SLO rojo o Insufficient VUs no se repite ni se oculta. El resultado debe
seguir informando carga ofrecida/realizada, descartes y censura.

## 1. Preparar una sola vez

Reservar inicialmente 10 GiB libres en el volumen del worktree y 20 GiB en E:.
La herramienta comprueba de nuevo el espacio antes de cada tanda/archivo.
Prever aproximadamente 5–7 horas, más la exportación/verificación de evidencias;
es estimación, no duración medida. No ejecutar otras cargas ni etapa4 a la vez.
Conectar a corriente y desactivar temporalmente la suspensión automática desde
la configuración de Windows. La herramienta no cambia el plan de energía.
Mantener Git Bash abierto; se puede apagar la pantalla.

### Arrancar los contenedores existentes antes del preflight

El preflight requiere los seis servicios de la campaña en marcha. No los crea
ni los arranca: con los contenedores detenidos puede terminar en `COMMAND_FAILED`.
En Docker Desktop, confirmar que los seis pertenecen al proyecto
`urbanpulse-exp2-v020` y usar sus contenedores existentes de la referencia
v0.2.1, con las cuotas y las fotografías aisladas ya verificadas.

Desde Git Bash se pueden identificar sin imprimir variables ni credenciales:

```bash
docker ps -a --filter label=com.docker.compose.project=urbanpulse-exp2-v020 \
  --format '{{.Names}}\t{{.Status}}'
```

Deben existir `urbanpulse-db`, `urbanpulse-backend`, `urbanpulse-mailpit`,
`urbanpulse-prometheus`, `urbanpulse-grafana` y `urbanpulse-postgres-exporter`.
Si falta alguno o pertenece a otro proyecto, detenerse y revisar su preparación;
no recrearlo desde develop ni tocar volúmenes o referencias para resolverlo.
No arrancar k6 ni el frontend en esta preparación.

Arrancar primero PostgreSQL. La segunda orden solo arranca los otros cinco si
`pg_isready` confirma que la base está disponible; si aún no lo está, esperar
y repetir esa segunda orden:

```bash
docker start urbanpulse-db
docker exec urbanpulse-db sh -c 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"' && \
  docker start urbanpulse-mailpit urbanpulse-prometheus urbanpulse-grafana \
    urbanpulse-postgres-exporter urbanpulse-backend
```

Esperar al menos60s tras el arranque para disponer de series recientes de
Prometheus y ejecutar el preflight. Esa espera no sustituye sus comprobaciones
de salud/identidad/recursos. El mismo requisito se aplica antes de reanudar si
se habían detenido los servicios. `docker start` conserva la configuración de
los contenedores existentes; no hay build, recreación, carga ni restauración.

**Validación real comunicada por Juanjo:** Windows/Git Bash, Compose5.1.1,
código `7ff6590e`; tras arrancar los seis servicios y esperar60s, resultado
«Preflight correcto. No se han ejecutado cargas». El `COMMAND_FAILED` anterior
correspondía a contenedores detenidos. Esto acredita el preflight, no las33
mediciones ni su ejecución completa sin intervención. La revisión de Nacho
ya está registrada para910895c6. Esta aclaración documental no cambia los módulos del
script: no exige actualizar el worktree de herramientas7ff6590e ni repetir ese
preflight por sí sola; `run` volverá a comprobar las condiciones al iniciarse.

Abrir Git Bash **en el worktree v0.2.0 existente**, con la v0.2.1 ya preparada
y cualificada. No regenerar bases, volver a copiar muestras ni renombrar
contenedores. Estos comandos solo obtienen las herramientas en otro worktree:

```bash
export MSYS_NO_PATHCONV=1
BASELINE="$(pwd -W)"
test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b
FROZEN="$(cd ../urbanpulse-exp2-v021 && pwd -W)"
test "$(git -C "$FROZEN" rev-parse HEAD)" = 9934ae72f2fc80cbfef73350340662218c8049c3
git fetch origin refs/heads/feature/exp2-campaign-orchestrator:refs/remotes/origin/feature/exp2-campaign-orchestrator
TOOLS_COMMIT="$(git rev-parse origin/feature/exp2-campaign-orchestrator)"
if test -e ../urbanpulse-exp2-tools; then
  test "$(git -C ../urbanpulse-exp2-tools rev-parse HEAD)" = "$TOOLS_COMMIT"
  test -z "$(git -C ../urbanpulse-exp2-tools status --porcelain)"
else
  git worktree add --detach ../urbanpulse-exp2-tools "$TOOLS_COMMIT"
fi
cd ../urbanpulse-exp2-tools
export EXP2_GIT_BASH="$(cygpath -am /usr/bin/bash.exe)"
ARCHIVE='E:/UrbanPulse-exp2-v021-auto'
mkdir -p /e/UrbanPulse-exp2-v021-auto
node --version
node scripts/performance/block2/campaign/cli.mjs preflight \
  --baseline "$BASELINE" --worktree "$FROZEN" --archive "$ARCHIVE"
```

Revisar el commit obtenido contra el head revisado de la PR antes de ejecutar.
Se registra en la campaña y no podrá cambiar al reanudar. Si ese worktree ya
existe con otro commit, se detiene: no sobrescribirlo ni actualizarlo a mitad de
campaña. Requiere Node 22 o posterior compatible, Git Bash, PowerShell 5.1,
WSL2 y Docker Desktop. No instala nada.

El preflight recupera JWT_SECRET desde el backend **en memoria**, compara los
entornos efectivos, cuotas reales/Compose, referencia y pools, comprueba salud
de Prometheus y series, espacio, host y aislamiento de las fotos. No imprime
secretos. Guarda `preflight.json` saneado en E: y no ejecuta cargas.

La consulta de configuración incluye explícitamente los perfiles `app`,
`loadtest` y `observability`. Compose5.1.1 omite el backend si falta `app`;
incluirlo en `config` no arranca ningún servicio ni cambia perfiles de carga.
Se admiten las cuotas en la representación numérica/string de Compose, pero se
siguen exigiendo exactamente los límites acordados.

### Actualizar las herramientas antes de iniciar la campaña

Solo si aún no existe `E:/UrbanPulse-exp2-v021-auto/state.json`. Un preflight
fallido no crea ese estado. Si ya hay campaña iniciada, conservar su commit y
revisar la incidencia antes de cambiar herramientas; no borrar el estado.
No se actualiza el worktree congelado ni se mueven etiquetas.

Abrir Git Bash en el worktree existente de v0.2.0. Este bloque no activa
`set -euo pipefail`; ante un error la función termina sin cerrar la terminal.
Obtiene el último head de la rama para comprobarlo contra la revisión de Nacho:

```bash
actualizar_exp2_tools() {
  export MSYS_NO_PATHCONV=1
  BASELINE="$(pwd -W)" || return
  test "$(git rev-parse HEAD)" = 0caed20e6d7322adeb5eec5608a46eb3f54c324b || return
  FROZEN="$(cd ../urbanpulse-exp2-v021 && pwd -W)" || return
  test "$(git -C "$FROZEN" rev-parse HEAD)" = 9934ae72f2fc80cbfef73350340662218c8049c3 || return
  ARCHIVE='E:/UrbanPulse-exp2-v021-auto'
  if test -f /e/UrbanPulse-exp2-v021-auto/state.json; then
    echo 'Hay una campaña iniciada: conservar herramientas y estado.'
    return 1
  fi
  test -z "$(git -C ../urbanpulse-exp2-tools status --porcelain)" || return
  git -C ../urbanpulse-exp2-tools fetch origin refs/heads/feature/exp2-campaign-orchestrator:refs/remotes/origin/feature/exp2-campaign-orchestrator || return
  TOOLS_COMMIT="$(git -C ../urbanpulse-exp2-tools rev-parse origin/feature/exp2-campaign-orchestrator)" || return
  git -C ../urbanpulse-exp2-tools switch --detach "$TOOLS_COMMIT" || return
  cd ../urbanpulse-exp2-tools || return
  export EXP2_GIT_BASH="$(cygpath -am /usr/bin/bash.exe)"
  node scripts/performance/block2/campaign/cli.mjs preflight \
    --baseline "$BASELINE" --worktree "$FROZEN" --archive "$ARCHIVE"
}
actualizar_exp2_tools
```

Si falla, conservar el código de parada y detenerse; no ejecutar `run`.
Aunque pase, las cargas requieren la revisión de Nacho sobre el código vigente.

## 2. Empezar las 33 mediciones

Tras revisión y preflight correcto, en la misma terminal:

```bash
export EXP2_CENSORED_PROTOCOL_ACCEPTED=yes
node scripts/performance/block2/campaign/cli.mjs run \
  --baseline "$BASELINE" --worktree "$FROZEN" --archive "$ARCHIVE"
```

No hace falta abrir otra terminal de monitorización ni pulsar entre tandas.
La consola muestra comienzos y archivos completados, no secretos ni volcados
de configuración. Los logs completos saneados quedan en la evidencia.
No iniciar otra instancia ni las llamadas manuales de #370 simultáneamente.

Orden: `create-closed`, `create-fixed`, `create-fixed-20`, `create-fixed-40`,
`create-ramping`, `map-closed`, `map-fixed-40`, `map-fixed-80`,
`map-fixed-160`, `map-fixed-320`, `map-ramping`. Cada una invoca el runner con
**3**, nunca treinta y tres repeticiones de un único perfil.

El runner restaura y espera reposo antes de cada repetición. La herramienta
espera también reposo al acabar cada tanda. Cuenta todas las altas201 del gzip,
incluido calentamiento/rampas/grace: r1/r2 son finales derivados; el SQL y el
recuento de candidatos se guardan solo después de r3 y se contrasta su crecimiento.

## 3. Parada y reanudación

Para interrumpir voluntariamente, usar Ctrl-C una vez y esperar el cierre.
No cerrar a la fuerza la terminal ni Docker. Se intentará detener solamente
el k6 identificado como propio y el árbol del runner, conservando lo escrito.
Una pérdida de alimentación o cierre forzoso puede dejar un k6 activo; el
preflight lo detecta y bloquea otra campaña. No borrar el contenedor/evidencias
sin identificar el intento. Nunca usar `down -v`, `prune` o borrar fotografías.

Si se cerró la terminal, volver a abrir Git Bash en el worktree v0.2.0 y cargar
estas variables, **sin actualizar las herramientas a otro commit**:

```bash
export MSYS_NO_PATHCONV=1
BASELINE="$(pwd -W)"
FROZEN="$(cd ../urbanpulse-exp2-v021 && pwd -W)"
cd ../urbanpulse-exp2-tools
export EXP2_GIT_BASH="$(cygpath -am /usr/bin/bash.exe)"
export EXP2_CENSORED_PROTOCOL_ACCEPTED=yes
ARCHIVE='E:/UrbanPulse-exp2-v021-auto'
node scripts/performance/block2/campaign/cli.mjs resume \
  --baseline "$BASELINE" --worktree "$FROZEN" --archive "$ARCHIVE"
```

Resume valida el manifiesto y los archivos SHA-256, omite tandas completas y
puede terminar un archivo pendiente sin lanzar de nuevo la carga. Los destinos
parciales se conservan; una nueva copia usa otro nombre temporal.

**Si la carga se interrumpió en r1/r2/r3, sale PARTIAL_REVIEW_REQUIRED.** El
runner congelado no tiene start-repetition: no hay recuperación automática
segura de ese fragmento. Se conservan incluso repeticiones completas del intento;
no se renumeran, eligen, borran ni repiten en silencio. Lo revisamos antes de seguir.

## Guardas y evidencias

- Menos de 512 MiB disponibles en Windows/WSL durante 60 s continuos o el mismo
  contenedor al ≥95 % de su RAM durante 60 s detiene la campaña. Una lectura
  ausente rompe continuidad; recrear el contenedor no hereda su contador.
- OOM nuevo, tres lecturas fallidas o más de 30 s sin vigilancia, caída inesperada
  durante carga, disco insuficiente o evidencia incompleta detienen. Las paradas
  que hace el propio runner entre repeticiones están permitidas.
- CPU alta, Hikari pendiente, SLO rojos y VUs agotados se registran; **no detienen**.
  La herramienta no diagnostica una causa raíz ni demuestra capacidad máxima.
- Recursos cada 5 s; host/WSL cada 10 s; eventos Docker desde antes del runner,
  incluso para OOM tras `--rm`. Prometheus se exporta después del reposo con paso
  de15 s. Se comprueba cobertura durante los contenedores de medida; `k6 version`
  no se cuenta como carga. Una métrica opcional ausente no se presenta como cero.
- La privacidad del kit verifica summary/gzip; los demás textos usan campos
  permitidos y un escaneo adicional. No se archivan .env, claves ni backups.
  Un fallo de privacidad conserva los originales localmente y no los publica.

Estructura en la unidad E: `state.json`, `preflight.json`, `work/` (evidencia de trabajo y
parciales conservados), `batches/<perfil>/` (copia sellada con `SHA256SUMS`) y
`report.json` al completar las once tandas. Los resultados del runner permanecen
en el worktree v0.2.1. No subir toda esta carpeta a GitHub.

Si se detiene, compartir solo el código mostrado y los informes saneados que
solicitemos. No modificar `state.json` para forzar la siguiente tanda. Los códigos
incluyen MEMORY_SUSTAINED, OOM, PROM_*, RESOURCE_*, DISK_SPACE, SQL_GROWTH_MISMATCH,
CAMPAIGN_DRIFT, LOG_IO/EVENTS_IO/EVIDENCE_IO/INFRA_* y PARTIAL_REVIEW_REQUIRED. No cambiar cuotas/Hikari/perfiles para
resolverlos unilateralmente. La campaña completa conserva resultados malos válidos.

## Tests sin cargas reales

### Incidente de memoria durante una tanda oficial

Si aparece `MEMORY_SUSTAINED`, conservar originales, checkpoint y worktree de
herramientas. No lanzar `run` ni `resume`, limpiar resultados, restaurar la base
o arrancar servicios automáticamente antes de recuperar las evidencias.
La guarda vigente exige60s con menos de512MiB disponibles en Windows/WSL,
o uso de al menos95% del límite de un contenedor. El código no distingue en
el mensaje cuál de esas condiciones se activó; se contrasta con `host.log`,
`resources.csv` y `events.log`. La muestra que dispara la guarda puede no llegar
a escribirse en host/resources, porque la comprobación precede a su escritura.

Recuperar primero, de forma privada: `state.json`, `preflight.json`, directorio
`work/` de la tanda, `runner.log`, `monitor.json` si existe, resultados originales
del runner y registros de Windows/Docker de la ventana. Si hubo apagado brusco,
la ausencia de monitor.json/summary no se rellena con valores inventados.
Antes de copiar, confirmar que no quedan orquestador/runner/k6 activos; no tomar
una copia cambiante como evidencia final. No modificar ni borrar el checkpoint.

Una tanda en running/validating necesita revisión aunque alguna repetición
haya terminado. El runner congelado no continúa directamente desde r2/r3;
por tanto no se edita state.json, renumera, repite o salta la tanda para forzar
el avance. Acordar la disposición del intento con Nacho después de revisar las
evidencias. Un fallo de infraestructura/memoria no se trata como un simple SLO
incumplido o nivel censurado válido: se conserva y clasifica explícitamente.

El relato «PC apagado o suspendido» no acredita ninguna de ambas causas. Separar
horas UTC del monitor/runner y eventos de suspensión/reanudación/apagado del host.
Cerrar aplicaciones ajenas y comprobar alimentación/suspensión del host no
autoriza cambiar cuotas, WSL, Hikari, perfiles o umbrales experimentales.

```bash
node --test 'scripts/performance/block2/campaign/*.test.mjs'
node --test 'scripts/performance/block2/**/*.test.mjs'
```

Incluyen una campaña simulada de once invocaciones/33 runId, fallo y reanudación
del archivo, interrupción parcial, corrupción, memoria, OOM y procesamiento de
tres originales gzip sintéticos con los helpers reales de privacidad/resultados.
No usan Docker real, fuentes externas ni cargas de la aplicación.
