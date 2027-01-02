# Servicio de auditoría

Guarda en su propia base de datos (`audit`) los eventos de auditoría que le envía la aplicación, y los sirve al auditor y al administrador. Cada evento se guarda una sola vez, y el registro no se puede modificar.

- **Qué hace y por qué:** spec [`lifecycle/020`](../../docs/specs/lifecycle/020-servicio-auditoria-minimo/spec.md) y [DD-003](../../docs/design-docs/DD-003-servicio-auditoria.md).
- **Quién le envía los eventos:** la aplicación, con `URBANPULSE_AUDIT_MODE=remote` (spec [`lifecycle/022`](../../docs/specs/lifecycle/022-envio-a-auditoria/spec.md)).
- **Qué se puede consultar:** la historia de cada incidencia y cuatro indicadores (spec [`lifecycle/024`](../../docs/specs/lifecycle/024-consultas-de-auditoria/spec.md)). Los indicadores salen de tres tablas resumen, que se actualizan con cada evento nuevo.

## Tests

Desde este directorio:

```bash
./mvnw -B verify
```

## Arrancarlo con Docker Compose

Desde la raíz del repositorio. `AUDIT_SERVICE_KEY` y `JWT_PUBLIC_KEY` van en `.env` o en el entorno; sin ellas, el servicio no arranca. La clave pública es la misma que usa la aplicación ([cómo generarla](../../docs/development.md#toda-la-aplicación-con-docker)).

```bash
docker compose --profile app up -d --build audit-db audit-service
docker compose ps audit-db audit-service
```

La API queda en `http://127.0.0.1:8082`. El puerto de gestión (8081), con la salud y las métricas, no se publica: Prometheus lo lee por la red interna.

## Consultar

Hace falta un token de `AUDITOR` o de `ADMIN`. Lo da la aplicación al iniciar sesión; el servicio lo comprueba por su cuenta. Con los usuarios de ejemplo del perfil `dev`:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"auditor@urbanpulse.dev","password":"urbanpulse-dev"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')
```

```bash
# La historia de una incidencia, de lo más reciente a lo más antiguo
curl -s -H "Authorization: Bearer $TOKEN" \
  "http://127.0.0.1:8082/api/v1/audit-events?incidentUuid=0b8f5c52-6d3e-4f57-8c1a-2e9d7a4b6c30"

# Cuánto pasan las incidencias en cada estado
curl -s -H "Authorization: Bearer $TOKEN" \
  "http://127.0.0.1:8082/api/v1/audit-stats/state-durations?from=2026-12-01&to=2026-12-31"
```

| Ruta | Qué da |
|---|---|
| `/api/v1/audit-events` | Las acciones, con filtros por incidencia, tipo de recurso, persona, acción y fechas |
| `/api/v1/audit-stats/activity` | Cuántas acciones de cada tipo hubo, por día o por semana |
| `/api/v1/audit-stats/reopened-rejected` | Cuántas veces se reabrió y se rechazó, por día o por semana |
| `/api/v1/audit-stats/state-durations` | Mediana y p90 de las horas en cada estado |
| `/api/v1/audit-stats/staff-activity` | Cuántas acciones hizo cada persona del personal |

**`state-durations` puede ir hasta 60 s por detrás:** su resultado se guarda en memoria durante ese tiempo, porque calcularlo es caro ([ADR-0032](../../docs/architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md)). Los demás se calculan en cada petición. Para apagar la caché, `SPRING_CACHE_TYPE=none`.

**Las uniones y separaciones** salen en la historia de las dos incidencias (spec [`lifecycle/030`](../../docs/specs/lifecycle/030-uniones-y-separaciones-en-auditoria/spec.md)). `relatedIncidentUuid` es la absorbida en una unión y la nueva en una separación. El periodo que corta una unión no cuenta en `state-durations`. En las anteriores a ese dato, el otro UUID está solo en el detalle.

Los indicadores piden `from` y `to`, en días de Madrid y con un máximo de 366. El contrato completo está en [`docs/openapi.json`](docs/openapi.json) y, con el servicio en marcha, en http://127.0.0.1:8082/swagger-ui.html.

## Reconstruir las tablas resumen

Las vacía y las vuelve a calcular desde el registro, que no se toca. Desde la raíz del repositorio, con la imagen ya construida:

```bash
docker compose --profile app run --rm audit-service --spring.profiles.active=rebuild
```

- **Cuándo:** una vez al desplegar la versión que añade estas tablas, para contar los eventos que ya había. Después, solo si cambia cómo se calculan o se detecta un error. Nunca se lanza sola.
- **También** si la aplicación empezó a enviar `relatedIncidentUuid` antes de actualizar el servicio: la migración rellena el dato, pero no los periodos. Por eso se despliega primero el servicio.
- **Qué pasa mientras tanto:** los eventos nuevos esperan y las consultas ven los datos de antes. Con 550.000 eventos tarda unos segundos ([medición](../../docs/specs/lifecycle/024-consultas-de-auditoria/medicion.md)).
- **Al terminar:** `state-durations` puede dar la cifra anterior hasta 60 s más, por su caché.
- **Si falla:** todo queda como estaba y termina con un código distinto de 0. Se puede repetir las veces que haga falta.

## Probar la ruta

Se envía dos veces el mismo evento: la primera responde 201, y la segunda, 200 sin guardar otra fila.

El comando lee la clave de la variable `AUDIT_SERVICE_KEY` de la terminal. Si solo está en `.env`, cárgala antes desde la raíz del repositorio:

```bash
export AUDIT_SERVICE_KEY="$(grep '^AUDIT_SERVICE_KEY=' .env | tail -n 1 | cut -d= -f2- | tr -d '\r')"
```

```bash
curl -i -X POST http://127.0.0.1:8082/internal/v1/audit-events \
  -H "Content-Type: application/json" \
  -H "X-Service-Key: $AUDIT_SERVICE_KEY" \
  -d '{"eventId":"7d1b6a1e-3f0c-4a6e-9a43-5b1a2c9d0e11","type":"INCIDENT_VALIDATED","version":1,
       "occurredAt":"2026-12-19T10:00:00Z","incidentUuid":"0b8f5c52-6d3e-4f57-8c1a-2e9d7a4b6c30",
       "actor":{"id":1,"role":"OPERATOR","name":"Operador"},
       "data":{"fromStatus":"REPORTED","toStatus":"VALIDATED"}}'
```

Sin la cabecera `X-Service-Key` responde 401.
