# Servicio de auditoría

Servicio que guarda los eventos de auditoría que le entrega el monolito, en su propia base de datos (`audit`).
Spec: [020-servicio-auditoria-minimo](../../docs/specs/lifecycle/020-servicio-auditoria-minimo/spec.md).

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

## Probar la ruta

Un mismo sobre enviado dos veces: la primera da 201 y la segunda 200, sin duplicar la fila.

```bash
curl -i -X POST http://127.0.0.1:8082/internal/v1/audit-events \
  -H "Content-Type: application/json" \
  -H "X-Service-Key: $AUDIT_SERVICE_KEY" \
  -d '{"eventId":"7d1b6a1e-3f0c-4a6e-9a43-5b1a2c9d0e11","type":"INCIDENT_VALIDATED","version":1,
       "occurredAt":"2026-12-19T10:00:00Z","incidentUuid":"0b8f5c52-6d3e-4f57-8c1a-2e9d7a4b6c30",
       "actor":{"id":1,"role":"OPERATOR","name":"Operador"},
       "data":{"fromStatus":"PENDING","toStatus":"VALIDATED"}}'
```

Sin la cabecera `X-Service-Key` responde 401.
