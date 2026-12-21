# Plan · 022 · Envío de la auditoría al servicio

Spec: [spec.md](spec.md)

Decisiones del plan:

- El listener usa `@Async` y `@TransactionalEventListener`, sin transacción propia, como `EmailNotificationListener`. `@ApplicationModuleListener` abriría una transacción y retendría una conexión hasta 15 s por envío.
- Se activa con `@ConditionalOnProperty`. En `local` el listener no existe y no se guarda ninguna publicación de más.
- El script reutiliza `scripts/volume-data/lib/psql.mjs`. Sin dependencias nuevas.

## Pasos

### 1. Construir el sobre

- Ficheros: `identity/audit/AuditEnvelopeFactory.java` (nuevo).
- Test que lo demuestra: `AuditEnvelopeFactoryTest`, con `UserDirectory` simulado.
  - Ciudadano sin nombre, y `nameOf` no se llama; personal con nombre; sistema sin actor; actor inexistente (criterios 7 y 8).
  - Con incidencia, sin incidencia e `INCIDENT` sin UUID (criterio 9).
  - Estados y detalle, presentes y ausentes; fecha en microsegundos; mismo `eventId` (criterios 1 y 10).
- Verificar: `./mvnw -q -Dtest=AuditEnvelopeFactoryTest test`
- [x] Hecho

### 2. Enviarlo

- Ficheros: `identity/audit/AuditDeliveryListener.java` (nuevo) y `application.yml` (`urbanpulse.audit.mode`).
- Test que lo demuestra: `AuditDeliveryIntegrationTest`, con PostgreSQL de Testcontainers y `FakeReceiver`.
  - Llega al receptor y a `audit_logs` con el mismo `eventId`; con *rollback* no llega (criterios 1 y 2).
  - Receptor con errores 503: las N acciones quedan en `audit_logs` y pendientes; al recuperarse y reenviar, llegan las N (criterio 3).
  - Conexión cortada tras recibir: el segundo envío lleva el mismo `eventId` (criterio 4).
  - Durante la entrega no hay transacción activa (criterio 5).
- Test que lo demuestra: `AuditDeliveryLocalModeTest`: sin la propiedad, el listener no existe y no queda nada pendiente (criterio 6).
- Verificar: `./mvnw -q "-Dtest=AuditDelivery*Test,AuditLogListenerIntegrationTest,ModularityTests" test`
- [x] Hecho

### 3. Configurarlo en Docker Compose

- Ficheros: `docker-compose.yml` (las tres variables en `backend`), `docs/deployment.md` (la variable nueva y el apartado "Entrega a los servicios") y `scripts/performance/README.md` (se mide con `remote` y `audit-service` levantado; `local`, solo como condición extra en `springApplicationJson`).
- Test que lo demuestra: `docker compose --profile app config` muestra las tres variables en `backend`, y `backend` no depende de `audit-service`.
- Verificar: `docker compose --profile app config --no-interpolate`
- [x] Hecho

### 4. Comparar los dos registros

- Ficheros: `scripts/audit-compare/compare.mjs`, `scripts/audit-compare/lib/diff.mjs`, `scripts/audit-compare/lib/queries.mjs`, sus tests, `README.md` y una línea en `.github/workflows/ci.yml`.
- Test que lo demuestra: `diff.test.mjs` y `queries.test.mjs`.
  - Iguales, falta, sobra, campo distinto, en camino, rechazado y texto borrado, con su código de salida (criterios 11 a 14).
  - La salida no contiene detalles ni nombres (criterio 12).
  - Sin `--since`, o con una fecha no válida, explica el uso y no consulta nada.
- Verificar: `node --test 'scripts/audit-compare/**/*.test.mjs'`
- [x] Hecho

### 5. Comprobarlo entero y documentarlo

- Ficheros: `docs/architecture/workspace.dsl` (quitar `Futuro` del servicio, su base y el envío; la consulta y el panel siguen como `Futuro`), `AGENTS.md` (canal de entrega y auditoría), `README.md` y `docs/architecture.md` (diagrama y tabla de eventos), `docs/specs/lifecycle/README.md` y `CHANGELOG.md`.
- Prueba manual, con `docker compose --profile app up -d --build`:
  1. Validar una incidencia y ver su registro en las dos bases.
  2. Parar `audit-service`, hacer cinco acciones y ejecutar el script: cinco en camino, código 2.
  3. Arrancarlo, esperar a que se reenvíen y repetir: sin diferencias, código 0.
- Verificar: `node scripts/audit-compare/compare.mjs --since <instante>`
- [x] Hecho

## Verificación final

- [ ] Suite completa en verde en el CI
- [x] Criterios 1 a 6 → `AuditDeliveryIntegrationTest` y `AuditDeliveryLocalModeTest`
- [x] Criterios 7 a 10 → `AuditEnvelopeFactoryTest`
- [x] Criterios 11 a 14 → `diff.test.mjs` y `queries.test.mjs`
- [x] `docs/api/openapi.json` no cambia
- [x] Spec en `estado: implementada`

## ¿Qué haría fallar esto?

- El sobre no encaja con lo que valida el servicio → acaba en `failed_events`; lo detecta la prueba manual del paso 5, que usa el servicio real.
- La clave no coincide → los envíos quedan pendientes y salta la alerta de la clave de servicio.
- Un `eventId` nuevo en cada reenvío → lo detecta el test del criterio 4.

## Riesgos y notas

- Los envíos comparten los hilos de `@Async` con los avisos y el correo. Con el servicio lento, los avisos podrían retrasarse unos segundos hasta que se abra el *Circuit Breaker* (5 fallos). Se mide en el paso 7 del DD-003; no se añade un grupo de hilos propio sin esa medición.
- Los datos cargados por SQL (`scripts/volume-data`) no pasan por el monolito y no llegan al servicio. Si sus fechas caen después de `--since`, salen como falta.
