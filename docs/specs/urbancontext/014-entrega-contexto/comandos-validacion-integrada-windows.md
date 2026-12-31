# Validación integrada P5 en Windows después de Exp2

Paso6 del plan014 aprobado, refs #243. Estos son comandos de validación
funcional, **no resultados** ni otra campaña de rendimiento. Ejecutar solo
después de terminar/archivar Exp2, en un worktree de etapa4 separado. No tocar
v0.2.0/v0.2.1, referencias PostgreSQL, pools, fotografías ni herramientas de la
campaña. No requiere actualizar su worktree. Compose debe admitir `!override`
(2.24.4 o posterior; Docker Desktop5.1.1 lo admite).

## Preparación independiente

Desde la raíz de un clon existente, comprobar que no existe el destino antes
de crear el worktree. Si ya existe, revisar su estado; no sobrescribirlo.
Usar develop una vez integrada esta guía, o el head revisado de su PR.

```bash
git fetch origin develop
git worktree add --detach ../urbanpulse-p5-final origin/develop
cd ../urbanpulse-p5-final
git status --short
export MSYS_NO_PATHCONV=1
mkdir -p data/p5-final
git check-ignore data/p5-final/.env
```

Crear el fichero privado **solo una vez**. La clave AEMET sigue vacía y los
proveedores apagados. El par RS256 y las claves de servicio son independientes
de Exp2; no se imprimen ni se copian al informe. Si existe el fichero, se conserva.

```bash
node --input-type=module <<'JS'
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { generateJwtKeys } from './scripts/jwt-keys.mjs';
const file = 'data/p5-final/.env';
if (!existsSync(file)) {
  const values = { ...generateJwtKeys(), DB_NAME: 'urbanpulse',
    EXTERNAL_DATA_URBAN_ENABLED: 'false', EXTERNAL_DATA_AEMET_ENABLED: 'false', AEMET_API_KEY: '' };
  for (const key of ['DB_PASSWORD', 'AUDIT_DB_PASSWORD', 'EXTERNAL_DATA_DB_PASSWORD',
    'AUDIT_SERVICE_KEY', 'EXTERNAL_DATA_SERVICE_KEY', 'GRAFANA_ADMIN_PASSWORD']) {
    values[key] = randomBytes(32).toString('hex');
  }
  const base = readFileSync('.env.example', 'utf8').split(/\r?\n/)
    .filter(line => !Object.hasOwn(values, line.split('=')[0])).join('\n');
  writeFileSync(file, base + '\n' + Object.entries(values).map(([k,v]) => `${k}=${v}`).join('\n') + '\n',
    { flag: 'wx', mode: 0o600 });
}
JS
```

El wrapper elimina **solo dentro de un subshell** las variables heredadas de
la campaña y carga el fichero privado por Compose. El overlay usa nombres
`urbanpulse-p5-final-*`, volúmenes del proyecto y puertos distintos en loopback.
No publica las bases ni la API/gestión de datos externos. No copiar un `.env`
antiguo con configuraciones experimentales dentro de este fichero.

```bash
p5_final() (
  unset COMPOSE_FILE COMPOSE_PROFILES COMPOSE_PROJECT_NAME COMPOSE_ENV_FILES
  unset COMPOSE_PATH_SEPARATOR COMPOSE_DISABLE_ENV_FILE
  for key in ${!URBANPULSE_@} ${!EXTERNAL_DATA_@} ${!JWT_@} ${!AEMET_@} ${!DB_@}; do
    unset "$key"
  done
  unset BACKEND_DB_NAME BACKEND_ATTACHMENTS_VOLUME SPRING_PROFILES_ACTIVE SPRING_APPLICATION_JSON
  unset AUDIT_SERVICE_KEY AUDIT_DB_USER AUDIT_DB_PASSWORD GRAFANA_ADMIN_PASSWORD
  MSYS_NO_PATHCONV=1 COMPOSE_PARALLEL_LIMIT=1 docker compose \
    -p urbanpulse-p5-final --env-file data/p5-final/.env \
    --profile app --profile observability -f docker-compose.yml \
    -f services/external-data/compose.integrated-validation.yml "$@"
)
p5_final config --quiet
p5_final build
```

Si config/build falla, **no continuar**. Se construye de forma serial para
reducir trabajo simultáneo en el PC; no se cambian límites de la campaña.
Después de un build correcto:

```bash
p5_final up -d --wait
p5_final ps
curl -fsS http://localhost:19090/-/ready
OUT="data/p5-final/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT"
git rev-parse HEAD > "$OUT/sha.txt"
date -u +%FT%TZ > "$OUT/start-utc.txt"
p5_final images > "$OUT/images.txt"
```

No arrancar otro stack simultáneo para ganar tiempo ni ignorar un servicio
unhealthy. UI: http://localhost:18173; API: http://localhost:18080;
Prometheus: http://localhost:19090; Grafana: http://localhost:13000;
Mailpit: http://localhost:18025; auditoría: http://localhost:18082.
Usar las cuentas del perfil dev documentadas en `docs/development.md`.
No introducir cuentas ni datos personales de producción.

## Fuentes reales y evidencia inicial (V1–V3)

Editar el fichero privado, sin mostrarlo en la terminal:

```bash
notepad.exe "$(cygpath -w data/p5-final/.env)"
```

Activar primero `EXTERNAL_DATA_URBAN_ENABLED=true`. Mantener las URLs/campos
municipales aprobados; no sustituir descargas bloqueadas por fixtures. Después
de verificar los catálogos, añadir la clave propia a `AEMET_API_KEY` y activar
`EXTERNAL_DATA_AEMET_ENABLED=true`, estación6175X. Conservar PT1H, seis llamadas/h,
P7D, elegibilidad6h/25km y reintento municipal15min. No repetir la comprobación
de charset del30/12 ni guardar sobres/URLs temporales. Tras cada edición:

```bash
p5_final up -d --wait external-data-service
p5_final exec -T external-data-service curl -fsS \
  http://localhost:8081/actuator/health/readiness > "$OUT/readiness.json"
p5_final exec -T external-data-service curl -fsS \
  http://localhost:8081/actuator/prometheus > "$OUT/external-metrics.txt"
p5_final exec -T external-data-db sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$OUT/external-before.txt" <<'SQL'
select source,verified_at,active_version_id from catalog_sources order by source;
select s.source,v.content_hash,count(e.external_id) as entries from catalog_sources s
join catalog_versions v on v.id=s.active_version_id left join catalog_entries e on e.version_id=v.id
group by s.source,v.content_hash order by s.source;
select count(*) as observations,min(observed_at),max(observed_at) from weather_observations;
select count(*) as receipts,count(distinct event_id) as distinct_events from resolution_receipts;
select source,next_allowed_at,lease_until from refresh_states order by source;
SQL
```

Un proceso sano con proveedores desactivados no acredita F4. Esperar una copia
real válida y registrar fecha/huella; si el proveedor falla, conservar el estado
y marcar el caso pendiente. No acelerar cron ni agotar AEMET para demostrarlo.
Por la UI, crear incidencias de prueba en Málaga y abrir su contexto como operador:
barrio/distrito/candidatos y meteorología elegible con unidades, fecha y atribución,
o ausencia explícita. Conservar identificadores y capturas saneadas privadamente.

## Recuperación integrada (V4–V9)

Registrar UTC antes/después de cada acción. No ejecutar estos fallos durante #389.
Con una foto ya persistida, detener solo el servicio externo y crear otra incidencia
en la UI: la foto anterior sigue disponible y la nueva alta no espera al proveedor.

```bash
date -u +%FT%TZ
p5_final stop external-data-service
# Comprobar la UI anterior y crear la segunda incidencia de prueba.
p5_final exec -T postgres sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$OUT/pending.txt" <<'SQL'
select event_type,listener_id,count(*) as pending,min(publication_date) as oldest
from event_publication where completion_date is null group by event_type,listener_id;
SQL
p5_final start external-data-service
```

Esperar el reenvío normal, verificar una sola foto nueva y drenaje de pendientes;
no completar filas a mano. Comparar recibos distintos antes/después con la consulta
anterior. Para caída de su PostgreSQL, guardar la salida HTTP incluso si es503:

```bash
p5_final stop external-data-db
p5_final exec -T external-data-service curl -sS -w '\n%{http_code}\n' \
  http://localhost:8081/actuator/health/readiness > "$OUT/db-down-readiness.txt"
p5_final exec -T external-data-service curl -sS -w '\n%{http_code}\n' \
  http://localhost:8081/actuator/health/liveness > "$OUT/db-down-liveness.txt"
p5_final start external-data-db
# Esperar readiness200 sin reiniciar external-data-service para ocultar el fallo.
p5_final exec -T external-data-service curl -fsS \
  http://localhost:8081/actuator/health/readiness > "$OUT/db-recovered.json"
```

V6: con una entrega pendiente real y el servicio recuperado, `p5_final restart backend`;
comprobar persistencia del evento y entrega única. V7: por las acciones autorizadas
de UI, unir/separar reportes con fotos distintas y comparar originales/selecciones,
sin heredar una foto donde había ausencia. V8: validar catálogo completo y panel
0/1/N con Javier; V9: no provocar429 contra AEMET, usar los tests de fallos HTTP
ya existentes para las inyecciones deliberadas. Criterios completos en el
[runbook](validacion-despliegue.md), no marcarlos realizados con estas instrucciones.

## Archivo y parada

Guardar por caso: esperado/observado, SHA/imagen, UTC, estado correcto/fallido/
pendiente y rutas privadas de evidencias. No exportar serialized_event, tokens,
`.env`, claves ni snapshots completos a Git. Revisar privacidad antes de compartir.

```bash
date -u +%FT%TZ > "$OUT/end-utc.txt"
(cd "$OUT" && sha256sum *.txt *.json > SHA256SUMS)
mkdir -p /e/UrbanPulse-p5-validacion
cp -a "$OUT" /e/UrbanPulse-p5-validacion/
p5_final stop
```

Conservar contenedores/volúmenes y copias para recuperación. No usar `down -v`,
prune, generación/restauración de dataset ni borrar recibos. La validación local
no certifica AWS: repetir los casos aplicables sobre el despliegue coordinado.
