# Servicio de auditoría

Guarda en su propia base de datos (`audit`) los eventos de auditoría que le envía la aplicación. Cada uno se guarda una sola vez, y el registro no se puede modificar.

- **Qué hace y por qué:** spec [`lifecycle/020`](../../docs/specs/lifecycle/020-servicio-auditoria-minimo/spec.md) y [DD-003](../../docs/design-docs/DD-003-servicio-auditoria.md).
- **Quién le envía los eventos:** la aplicación, con `URBANPULSE_AUDIT_MODE=remote` (spec [`lifecycle/022`](../../docs/specs/lifecycle/022-envio-a-auditoria/spec.md)).

- **Qué calcula con ellos:** tres tablas resumen, que serán la base de los indicadores (spec [`lifecycle/024`](../../docs/specs/lifecycle/024-consultas-de-auditoria/spec.md)). Se actualizan con cada evento nuevo.

## Tests

Desde este directorio:

```bash
./mvnw -B verify
```

## Arrancarlo con Docker Compose

Desde la raíz del repositorio. `AUDIT_SERVICE_KEY` va en `.env` o en el entorno; sin ella, el servicio no arranca.

```bash
docker compose --profile app up -d --build audit-db audit-service
docker compose ps audit-db audit-service
```

La API queda en `http://127.0.0.1:8082`. El puerto de gestión (8081) no se publica.

## Reconstruir las tablas resumen

Las vacía y las vuelve a calcular desde el registro, que no se toca. Desde la raíz del repositorio, con la imagen ya construida:

```bash
docker compose --profile app run --rm audit-service --spring.profiles.active=rebuild
```

- **Cuándo:** una vez al desplegar la versión que añade estas tablas, para contar los eventos que ya había. Después, solo si cambia cómo se calculan o se detecta un error. Nunca se lanza sola.
- **Qué pasa mientras tanto:** los eventos nuevos esperan y las consultas ven los datos de antes. Con 550.000 eventos tarda unos segundos ([medición](../../docs/specs/lifecycle/024-consultas-de-auditoria/medicion.md)).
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
