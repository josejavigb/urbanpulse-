# Plan · 019 · Filtrar los avisos por fecha

Spec: [spec.md](spec.md)

Cambios fuera de `lifecycle`, declarados en "Impacto en otros módulos" de la spec y propuestos por Nacho en la revisión:

- **`shared` (Nacho):** clase nueva `shared.MalagaDays` (paso 1).
- **`search` (Javi):** `IncidentMapService` y `StaffIncidentInboxService` pasan a usar `shared.MalagaDays` en lugar de su conversión privada (paso 2). Sus tests no se tocan.

## Pasos

### 1. `shared.MalagaDays`

- Ficheros: `shared/MalagaDays.java`, `shared/MalagaDaysTest.java`.
- Test que lo demuestra (criterio 22): un día normal; el 29 de marzo y el 25 de octubre de 2026 (23 h y 25 h hasta el día siguiente); `null` → `null`; `LocalDate.MAX` en `startOfFollowingDay` → `DateTimeException`.
- Verificar: `./mvnw -q -Dtest=MalagaDaysTest test`
- [x] Hecho

### 2. `search` usa `shared.MalagaDays`

- Ficheros: `search/IncidentMapService.java`, `search/StaffIncidentInboxService.java`. Sin tocar ningún test.
- Test que lo demuestra: sus tests actuales, sin cambios, siguen en verde: `IncidentMapServiceTest`, `StaffIncidentInboxServiceTest`, `IncidentMapControllerTest`, `StaffIncidentInboxControllerTest`, `IncidentMapAuthenticatedHttpTest` e `IncidentMapOpenApiContractTest`. Es un refactor sin cambio de comportamiento, así que no hay rojo previo: lo protege que los tests pasen antes y después.
- Verificar: `./mvnw -q -Dtest='IncidentMapServiceTest,StaffIncidentInboxServiceTest,IncidentMapControllerTest,StaffIncidentInboxControllerTest,IncidentMapAuthenticatedHttpTest,IncidentMapOpenApiContractTest' test`
- [x] Hecho

### 3. Consultas con rango en `NotificationRepository`

- Ficheros: `lifecycle/domain/NotificationRepository.java`, `NotificationRepositoryIntegrationTest.java`.
- Dos consultas nuevas, primera página y con cursor, con `createdAt >= :from and createdAt < :to`. Las actuales no cambian y siguen sirviendo al listado sin filtro. Si solo llega uno de los dos extremos, el otro es un límite fijo fuera de cualquier dato (`MIN_CREATED_AT` y `MAX_CREATED_AT` del servicio), para que las dos consultas tengan siempre el rango en el índice y no haya cuatro variantes.
- Test que lo demuestra: con PostgreSQL, el rango incluye `from`, excluye `to`, respeta el orden `created_at desc, id desc`, el desempate por `id` con el cursor y el destinatario (criterios 1, 5 y 6 a nivel de repositorio).
- Verificar: `./mvnw -q -Dtest=NotificationRepositoryIntegrationTest test`
- [x] Hecho

### 4. `NotificationService.findMine` con días

- Ficheros: `lifecycle/NotificationService.java`, `lifecycle/InvalidNotificationFilterException.java` (extiende `shared.ValidationDomainException`), `NotificationServiceTest.java` y, solo por la firma nueva, `web/NotificationControllerTest.java`.
- Orden: cursor (400) → usuario actual (401) → `createdFrom` posterior a `createdTo` (422 en `createdFrom`, "createdFrom no puede ser posterior a createdTo") → conversión con `MalagaDays` (422 en el campo que no se puede representar) → consulta. Sin filtro, las consultas de siempre.
- Test que lo demuestra (criterios 2, 3, 7, 9 y 21): conversión de los días a instantes de Madrid, las variantes con uno o ninguno, y que un 422 no consulta el repositorio.
- Verificar: `./mvnw -q -Dtest='NotificationServiceTest,NotificationControllerTest' test`
- [x] Hecho

### 5. `GET /api/v1/notifications?createdFrom=&createdTo=` y contrato

- Ficheros: `lifecycle/web/NotificationController.java`, `NotificationControllerTest.java`, `LifecycleOpenApiErrorsIntegrationTest.java` (sin cambios si la tabla ya cubre 400/401/422), `NotificationIntegrationTest.java`, `docs/api/openapi.json`.
- Test que lo demuestra: web (criterios 7, 8, 12: 200 con los dos parámetros, 400 `MALFORMED_REQUEST` con `2026-13-01`, `ayer` y `2026-12-07T10:00:00Z`, 401 y 422 con ProblemDetail); integración con Testcontainers (criterios 1 a 6, 10 y 11); `OpenApiContractTest` con la instantánea regenerada.
- Verificar: `./mvnw -q -Dtest='NotificationControllerTest,NotificationControllerAuthenticationTest,NotificationIntegrationTest,LifecycleOpenApiErrorsIntegrationTest,OpenApiContractTest' test`
- [x] Hecho

### 6. Medición (criterio 13)

- Ficheros: `docs/specs/lifecycle/019-filtrar-avisos-por-fecha/medicion.md`.
- Con la plantilla de 100.000 de `scripts/volume-data` en la versión 2 (`generate --size 100000` si no lo es; nunca la de 1.000.000) y `restore 100000` en `urbanpulse_bench`: `EXPLAIN (ANALYZE, BUFFERS)` del SQL de Hibernate de las dos consultas nuevas, para el destinatario con más avisos, con un día y con un año, primera página y con cursor.
- Se acepta con `Index Scan` sobre `notifications_recipient_created_idx`, sin `Sort`, y del orden de `pageSize + 1` filas leídas.
- [x] Hecho

### 7. Pantalla de avisos

- Ficheros: `frontend/src/features/lifecycle/notifications/notificationsApi.ts`, `NotificationList.tsx`, `notifications.css`, `NotificationList.test.tsx`, `notificationsApi.test.ts`.
- Test que lo demuestra: criterios 14 a 20 (Vitest, Testing Library y MSW).
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/notifications`
- [x] Hecho

### 8. Cierre

- Ficheros: `CHANGELOG.md`, `spec.md` (`implementada`), este plan.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`.
- [x] Hecho

## Verificación final

- [x] Suite completa del backend (`./mvnw -B verify`, con `ModularityTests`): la ejecuta el CI al hacer push (acordado con el equipo); el resultado va en la descripción de la PR.
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 6 y 10 → `NotificationIntegrationTest.dateFilter_*` (y el repositorio en `NotificationRepositoryIntegrationTest`)
  - Criterio 7 → `NotificationServiceTest.findMine_withFromAfterTo_*` y `NotificationControllerTest.listMine_withFromAfterTo_returns422`
  - Criterio 8 → `NotificationControllerTest.listMine_withUnparsableDate_returns400`
  - Criterio 9 → `NotificationServiceTest.findMine_withUnrepresentableCreatedTo_*`
  - Criterio 11 → `NotificationIntegrationTest.dateFilter_doesNotChangeTheUnreadCount`
  - Criterio 12 → `NotificationControllerAuthenticationTest` y `NotificationIntegrationTest`
  - Criterio 13 → `medicion.md`
  - Criterios 14 a 20 → `NotificationList.test.tsx`
  - Criterio 22 → `MalagaDaysTest` y los tests de `search` sin tocar
- [x] `docs/api/openapi.json` y tipos del frontend regenerados.
- [x] `workspace.dsl` y ADR: sin cambios.

## ¿Qué haría fallar esto?

- Que la conversión de `search` cambie al moverla → lo detectan sus tests actuales, sin tocar.
- Que el rango se aplique con `<=` en el día siguiente → lo detecta el criterio 2 (avisos en el borde de medianoche).
- Que el filtro rompa el cursor → criterios 4 y 5.
- Que la consulta ordene en memoria o recorra todos los avisos → la medición.

## Riesgos y notas

- Pregunta a Fernando (P3 de la spec): "Desde" y "Hasta" o un único "Día". Sin respuesta, se implementa "Desde" y "Hasta" y se pregunta en la descripción de la PR.
