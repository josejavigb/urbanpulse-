# Plan · 012 · Prioridad asistida por categoría

Spec: [spec.md](spec.md) · Issue: **#300** · PR: **#302** (una sola PR con spec, plan, código, tests y documentación, `Closes #300`) · Cambios declarados a P1 (Nacho): `adminMessages.ts` y `AdminHomePage.tsx`

## Contexto

RF10 pide prioridad "manual o asistida" con justificación, y RF18, auditar las decisiones asistidas. Hoy solo existe la manual (spec `lifecycle/004`). Este plan añade, todo en `lifecycle` salvo lo declarado:

- En el backend: la tabla y la entidad `PrioritySuggestion`, la columna `priority_changes.assisted`, `PrioritySuggestionService` (listar, fijar, quitar y consultar la de una incidencia), `acceptedSuggestion` en `:set-priority`, la auditoría y 4 rutas nuevas.
- En el frontend: el botón "Usar la sugerida" en `PriorityForm`, la pantalla `/admin/priority-suggestions` y los dos textos de auditoría.

No hay dependencias nuevas en `pom.xml` ni en `frontend/package.json`, ni índices nuevos (decisión 11 de la spec).

## Hechos comprobados en `develop` (`52510a8`)

- **`lifecycle`:**
  - `PriorityService.setPriority(incidentId, priority, reason)` es `@Transactional`: `requireAnyRole(OPERATOR)` → `currentUserId()` → `IncidentService.changePriority` → guarda `PriorityChange.record(...)` → publica `AuditableAction` con `INCIDENT_PRIORITY_CHANGED`, tipo `INCIDENT` y el detalle `priorityLabel(old) + " → " + new`.
  - `PriorityChange.record(incidentId, actorId, oldPriority, newPriority, reason, createdAt)` es la única fábrica; `PriorityService.toResponse` construye `PriorityChangeResponse`.
  - `PriorityController` (`/api/v1/incidents`) tiene `:set-priority` y `/{id}/priority-changes`, con sus `@ApiResponse`. `SetPriorityRequest(priority, reason)`.
  - `LifecycleOpenApiErrorsIntegrationTest` enumera cada operación de `lifecycle` con sus errores exactos: el 422 de `:set-priority` hoy es solo `VALIDATION_ERROR`.
  - `HistoryRoles.staff()` da `OPERATOR`, `TECHNICIAN` y `ADMIN`.
- **`incidents`:** `IncidentPriorityChange(oldPriority, incident)`, y `IncidentResponse.categoryId` (nulo si no tiene). `IncidentService.findById` da 404 `INCIDENT_NOT_FOUND`. `incidents.InvalidCategoryException(categoryId)` (422 `INVALID_CATEGORY`) está en el paquete raíz de `incidents`, su API pública, y `lifecycle` la reutiliza (P3 → P2 está permitido; sugerencia de Nacho en la #302).
- **`identity`:** `CatalogService.categoryExists`, `requireAnyRole`, `currentUserId`. `GET /api/v1/categories?includeInactive=true` solo para `ADMIN`. Los controladores de `identity` crean con `ResponseEntity.created(location)`.
- **Migraciones:** la última de `develop` es `V202612051200__lifecycle_add_notification_email_claimed_at.sql`.
- **Frontend:**
  - `PriorityForm` envuelve `ReasonForm` con un `SelectField`; `lifecycleApi.setPriority` manda `{ priority, reason }`. Sus tests están en `StaffActionPanel.test.tsx`, que comprueba el cuerpo exacto `{ priority: 'URGENT', reason: ... }`.
  - Los tipos se generan de `docs/api/openapi.json` en `pretest` y `prebuild` (`npm run generate:api`).
  - Rutas en `app/access.ts` (`protectedRoutes`, con dueño) y `app/routes.tsx`; el guardia de `/admin…` lo prueba `app/navigation.test.tsx`. El texto de `FORBIDDEN` está en `lib/errors.ts`.
  - MSW (`test/server.ts`) avisa, sin fallar, de las peticiones sin handler.

## Decisiones de este plan (a aprobar junto con él)

1. **Un servicio nuevo, `PrioritySuggestionService`**, en la raíz de `lifecycle`, para listar, fijar, quitar y consultar la sugerencia de una incidencia. `PriorityService` usa el `PrioritySuggestionRepository` (mismo módulo) solo para leer la sugerencia al aceptar.
2. **El 201 o el 200 lo decide el servicio.** `set` devuelve `PrioritySuggestionSetResult(PrioritySuggestionResponse suggestion, boolean created)`; el controlador responde `ResponseEntity.created(/api/v1/priority-suggestions/{categoryId})` si `created`, y `ok` si no. Fijar la misma que ya tiene no toca la fila ni `updatedAt` (decisión 8 de la spec: sin cambio, sin auditoría).
3. **Orden de errores de `PUT`:** `@Valid` y JSON (422 y 400) → rol (401, 403) → `categoryExists` (422 `INVALID_CATEGORY`). `DELETE`: rol → 404 `PRIORITY_SUGGESTION_NOT_FOUND`, sin mirar el catálogo (decisión 3).
4. **La aceptación, después de `changePriority`** (decisión 9 de la spec): con `acceptedSuggestion = true`, `PriorityService` lee la sugerencia de `change.incident().categoryId()` dentro de la misma transacción y lanza la excepción 422 antes de guardar el `PriorityChange` ni publicar nada. `Boolean` nulo vale `false`.
5. **`PriorityController` gana `GET /incidents/{id}/priority-suggestion`**, que llama a `PrioritySuggestionService.forIncident`; las rutas de `/priority-suggestions` van en un `PrioritySuggestionController` nuevo.
6. **Frontend: `acceptedSuggestion` solo se envía si se usó el botón.** Sin pulsar "Usar la sugerida", el cuerpo sigue siendo `{ priority, reason }` (el backend lo toma como `false`), así que el test actual de `StaffActionPanel` no cambia. Pulsado, va `true`; pulsado y cambiado el selector, va `false` (criterio 20).
7. **La pantalla de administración vive en `frontend/src/features/lifecycle/admin/`.** Su cliente (`prioritySuggestionsApi.ts`) solo tiene las tres llamadas de `/api/v1/priority-suggestions`. Las categorías las pide con `listCatalog<Category>('categories')` (que ya manda `includeInactive=true`) y el tipo `Category` de `features/identity/admin/adminApi.ts`, la carga y su error se muestran con `LoadState` de `features/identity/admin/CatalogPageState.tsx`, y el aspecto, con `admin.css`. Se reutilizan sin cambiarlos, con permiso de Nacho (su comentario en la #302); al principio el plan duplicaba el cliente de categorías y se corrigió tras su revisión (spec, decisión 14).
8. **Instantánea OpenAPI en cada paso que cambia el contrato:** `OpenApiContractTest` no está nunca en rojo (AGENTS.md: no se avanza con un test en rojo). Los pasos 4 (`assisted` en `PriorityChangeResponse`) y 5 (rutas nuevas y `acceptedSuggestion`) regeneran `docs/api/openapi.json` con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y lo suben en su commit. El paso 7 solo comprueba el cliente generado.

## Pasos

Uno cada vez; en cada paso, primero el test (rojo) y después el código (verde). En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: `spec.md` (`estado: aprobada`) y este plan.
- Test que lo demuestra: ninguno (preparación).
- `git fetch origin && git merge origin/develop` y comprobar la última migración de `develop` antes de fijar los nombres de los pasos 1 y 2.
- Verificar: `./mvnw -B verify` y `cd frontend && npm ci && npm test` como línea base: anotar el número de tests.
- Línea base (`develop` en `2170239`): backend 1635 tests, 0 fallos; frontend 537 tests en 52 ficheros.
- [x] Hecho

### 1. `priority_changes.assisted` y `PriorityChange` (primero el test)
- Ficheros:
  - `db/migration/V202612061200__lifecycle_add_priority_change_assisted.sql`: `assisted boolean not null default false`.
  - `lifecycle/domain/PriorityChange.java`: `@Column(nullable = false) private boolean assisted` y el parámetro nuevo en `record(...)`.
  - `lifecycle/PriorityService.java`: pasa `false` (sin cambiar aún el comportamiento).
- Test que lo demuestra:
  - `PriorityChangeTest`: la fábrica guarda `assisted` `true` y `false`.
  - `DatabaseMigrationTest`: `priority_changes.assisted` no admite nulos y su valor por defecto es `false`; ningún índice nuevo sobre `priority_changes`.
  - `PriorityChangeRepositoryIntegrationTest`: una fila insertada por SQL sin `assisted` (como las anteriores a la migración) se lee con `assisted = false` (criterio 18, parte de datos).
- Verificar: `./mvnw -Dtest='PriorityChangeTest,DatabaseMigrationTest,PriorityChangeRepositoryIntegrationTest,PriorityServiceTest,BackendApplicationTest' test`
- [x] Hecho

### 2. Tabla, entidad y repositorio `PrioritySuggestion` (primero el test)
- Ficheros:
  - `db/migration/V202612061210__lifecycle_create_priority_suggestions.sql`: la tabla de la spec, con `CHECK` de los cuatro valores, sin FK y sin más índices que la PK.
  - `lifecycle/domain/PrioritySuggestion.java`: `categoryId` como `@Id` asignado, `priority`, `updatedBy`, `updatedAt` (truncado a micros); fábrica `create(...)` y `change(priority, updatedBy, updatedAt)`, sin setters.
  - `lifecycle/domain/PrioritySuggestionRepository.java`: `findAllByOrderByCategoryIdAsc()`.
- Test que lo demuestra:
  - `lifecycle/domain/PrioritySuggestionTest`: la fábrica y `change` guardan los campos y truncan a micros.
  - `DatabaseMigrationTest`: `priority_suggestions` sin FK, solo la PK como índice, columnas no nulas y la `CHECK` admite los cuatro valores de `IncidentPriority` y rechaza otro.
  - `lifecycle/domain/PrioritySuggestionRepositoryIntegrationTest`: guarda, sustituye, borra y lista por `categoryId` ascendente.
- Verificar: `./mvnw -Dtest='PrioritySuggestionTest,DatabaseMigrationTest,PrioritySuggestionRepositoryIntegrationTest,BackendApplicationTest' test`
- [x] Hecho

### 3. `PrioritySuggestionService` y sus excepciones (primero el test)
- Ficheros (raíz de `lifecycle`):
  - `PrioritySuggestionService.java`: `list()`, `set(categoryId, priority)`, `remove(categoryId)` y `forIncident(incidentId)`, con la auditoría `PRIORITY_SUGGESTION_SET` y `PRIORITY_SUGGESTION_REMOVED` (tipo `CATEGORY`).
  - `PrioritySuggestionResponse.java`, `IncidentPrioritySuggestionResponse.java` y `PrioritySuggestionSetResult.java`.
  - `PrioritySuggestionNotFoundException.java` (404 `PRIORITY_SUGGESTION_NOT_FOUND`), que extiende `shared.DomainException`. Para la categoría no válida se reutiliza `incidents.InvalidCategoryException` (422 `INVALID_CATEGORY`).
- Test que lo demuestra: `lifecycle/PrioritySuggestionServiceTest`, con Mockito:
  - criterio 1: categoría activa sin sugerencia → guarda, `created = true` y publica "sin sugerencia → HIGH";
  - criterio 2: `MEDIUM → HIGH` con `created = false` y su auditoría; la misma prioridad → `created = false`, sin guardar ni publicar;
  - criterio 3: `categoryExists` falso → `incidents.InvalidCategoryException`, sin guardar ni publicar;
  - criterio 5: quita y publica "HIGH → sin sugerencia" sin consultar el catálogo; sin sugerencia → 404;
  - criterio 6: `list()` devuelve lo del repositorio en orden;
  - criterio 7: `InOrder` rol → resto; con 401 y 403 no lee, no guarda y no publica;
  - criterios 8 a 10: `forIncident` con `HistoryRoles.staff()`; con sugerencia da `HIGH`; sin categoría o sin sugerencia, `suggestedPriority` nula; el 403 del `CITIZEN` sin leer nada y el 404 de `findById`.
- Verificar: `./mvnw -Dtest='PrioritySuggestionServiceTest,ModularityTests' test`
- [x] Hecho

### 4. `PriorityService`: aceptar la sugerencia y `assisted` en el historial (primero el test)
- Ficheros:
  - `lifecycle/PriorityService.java`: `setPriority(incidentId, priority, reason, Boolean acceptedSuggestion)`, la comprobación de la decisión 4, " (asistida)" en el detalle y `assisted` en `toResponse`.
  - `lifecycle/PriorityChangeResponse.java`: `boolean assisted`.
  - `lifecycle/PrioritySuggestionUnavailableException.java` (422 `PRIORITY_SUGGESTION_UNAVAILABLE`) y `PrioritySuggestionMismatchException.java` (422 `PRIORITY_SUGGESTION_MISMATCH`).
- Test que lo demuestra: `PriorityServiceTest` (los tests actuales pasan a la firma nueva con `null`, sin cambiar lo que comprueban):
  - criterio 11: guarda con `assisted = true` y publica "sin prioridad → HIGH (asistida)";
  - criterio 12: `URGENT` contra `HIGH` → `PrioritySuggestionMismatchException`, sin guardar ni publicar;
  - criterio 13: sin categoría y con categoría sin sugerencia → `PrioritySuggestionUnavailableException`, sin guardar ni publicar;
  - criterio 14: `null` y `false`, con o sin sugerencia y con una prioridad distinta de la sugerida → `assisted = false`, el detalle de siempre y sin leer la sugerencia;
  - criterio 16: los 409 de `changePriority` llegan antes y la sugerencia no se lee (`verifyNoInteractions` del repositorio);
  - criterio 17: `history` devuelve `assisted` de cada fila.
- Contrato: `assisted` en `PriorityChangeResponse` cambia el esquema, así que se regenera `docs/api/openapi.json` con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` (decisión 8). Solo debe cambiar `assisted` en `PriorityChangeResponse`.
- Verificar: `./mvnw -Dtest='PriorityServiceTest,ModularityTests,OpenApiContractTest' test`
- [x] Hecho

### 5. Controladores (primero el test)
- Ficheros:
  - `lifecycle/web/SetPrioritySuggestionRequest.java` y `lifecycle/web/PrioritySuggestionController.java` (`GET`, `PUT` y `DELETE /api/v1/priority-suggestions…`, con sus `@ApiResponse`).
  - `lifecycle/web/SetPriorityRequest.java`: `Boolean acceptedSuggestion`.
  - `lifecycle/web/PriorityController.java`: pasa `acceptedSuggestion`, `GET /{id}/priority-suggestion` y los 422 nuevos en los `@ApiResponse` de `:set-priority`.
- Test que lo demuestra:
  - `lifecycle/web/PrioritySuggestionControllerTest` (`@WebMvcTest`): criterio 1 (201 y `Location`), criterio 2 (200 sin `Location`), criterio 3 (422 `INVALID_CATEGORY`), criterio 4 (sin prioridad 422; `"BANANA"` y `categoryId` no numérico 400, sin llamar al servicio), criterio 5 (204 y 404), criterio 6 (lista en orden), criterio 7 (401 y 403 en las tres rutas).
  - `PriorityControllerTest`: criterios 8 y 10 (200, 401, 403, 404 y id no numérico 400), criterio 12 y 13 (los dos 422 nuevos como ProblemDetail), criterio 14 (sin el campo llega `null` al servicio), criterio 15 (con `acceptedSuggestion = true` y motivo vacío o en blanco, 422 sin llamar al servicio) y criterio 17 (`$.items[0].assisted`).
  - `LifecycleOpenApiErrorsIntegrationTest`: las 4 operaciones nuevas con sus errores de la tabla de la spec, y el 422 de `:set-priority` con `VALIDATION_ERROR`, `PRIORITY_SUGGESTION_UNAVAILABLE` y `PRIORITY_SUGGESTION_MISMATCH`.
- Contrato: se regenera `docs/api/openapi.json` con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` (decisión 8). Solo deben cambiar: las 4 operaciones nuevas, `acceptedSuggestion` en `SetPriorityRequest`, los esquemas `SetPrioritySuggestionRequest`, `PrioritySuggestionResponse` e `IncidentPrioritySuggestionResponse`, y los 422 de `:set-priority`.
- Verificar: `./mvnw -Dtest='PrioritySuggestionControllerTest,PriorityControllerTest,LifecycleOpenApiErrorsIntegrationTest,OpenApiContractTest' test`
- [x] Hecho

### 6. Integración de punta a punta
- Ficheros: solo los tests de este paso.
- Test que lo demuestra:
  - `lifecycle/PrioritySuggestionIntegrationTest` (`@SpringBootTest`, Testcontainers, `@RecordApplicationEvents`, `asUser` de `LifecycleTestUsers`): criterios 1 y 2 por HTTP y en la base de datos (201 con `Location`, 200, auditoría solo si cambia); criterio 5 con una categoría dada de baja; criterio 6; criterios 8 y 9.
  - `PriorityIntegrationTest`: criterio 11 (`priority_changes.assisted = true` y detalle " (asistida)"), criterio 12 después de que el `ADMIN` cambie la sugerencia, criterio 13, criterio 14, criterio 17 con un cambio asistido y otro manual, y criterio 18 (una fila sin `assisted` sale con `false` en el historial).
- Verificar: `./mvnw -Dtest='PrioritySuggestionIntegrationTest,PriorityIntegrationTest' test`
- [x] Hecho

### 7. Comprobación del cliente generado
- Ficheros: ninguno (la instantánea ya se regeneró en los pasos 4 y 5, decisión 8).
- Test que lo demuestra: `OpenApiContractTest` (en verde desde el paso 5) y la compilación del frontend con los tipos generados de la instantánea.
- Verificar: `./mvnw -Dtest=OpenApiContractTest test` y `cd frontend && npm run generate:api && npm run build`
- [x] Hecho

### 8. Frontend: cliente (primero el test)
- Ficheros:
  - `frontend/src/features/lifecycle/lifecycleApi.ts`: `fetchPrioritySuggestion(incidentId, signal)` y `setPriority(incidentId, priority, reason, acceptedSuggestion?)`, que solo añade el campo si viene (decisión 6).
  - `frontend/src/features/lifecycle/admin/prioritySuggestionsApi.ts`: `listPrioritySuggestions`, `putPrioritySuggestion` y `deletePrioritySuggestion`, con los tipos generados. Las categorías, con `listCatalog` de `identity` (decisión 7; tras la revisión de Nacho se quitó el `listCategories` duplicado).
- Test que lo demuestra:
  - `lifecycleApi.test.ts`: rutas y cuerpos (con y sin `acceptedSuggestion`).
  - `admin/prioritySuggestionsApi.test.ts`: método, ruta y cuerpo de cada llamada.
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/lifecycleApi.test.ts src/features/lifecycle/admin/prioritySuggestionsApi.test.ts`
- [x] Hecho

### 9. Frontend: "Usar la sugerida" en `PriorityForm` (primero el test)
- Ficheros:
  - `frontend/src/features/lifecycle/PriorityForm.tsx`: pide la sugerencia al montarse; "Sugerida: Alta" y el botón; la aceptación se quita al cambiar el selector.
  - `frontend/src/features/lifecycle/lifecycleMessages.ts`: `PRIORITY_SUGGESTION_MISMATCH` y `PRIORITY_SUGGESTION_UNAVAILABLE` con "La sugerencia ha cambiado. Vuelve a abrir el formulario para ver la actual.".
  - `frontend/src/features/lifecycle/StaffActionPanel.test.tsx`: solo un handler por defecto de `GET …/priority-suggestion` con `suggestedPriority` nula, para que sus tests no dependan de un aviso de MSW. Ninguna expectativa cambia.
- Test que lo demuestra: `frontend/src/features/lifecycle/PriorityForm.test.tsx` (MSW): criterio 19 (texto, botón, selector en "Alta" y cuerpo con `acceptedSuggestion: true`), criterio 20 (`false` tras cambiar el selector), criterio 21 (sugerencia nula y fallo 500: sin botón y el cambio manual funciona), criterio 22 (los dos 422: el mensaje y el formulario sigue abierto) y criterio 23 (sin motivo no se envía nada).
- Verificar: `cd frontend && npx vitest run src/features/lifecycle`
- [x] Hecho

### 10. Frontend: pantalla "Prioridad sugerida" en `/admin` (primero el test)
- Ficheros:
  - `frontend/src/features/lifecycle/admin/PrioritySuggestionsPage.tsx` (y su CSS si hace falta).
  - `frontend/src/features/lifecycle/lifecycleMessages.ts`: `INVALID_CATEGORY` con "La categoría no existe o está dada de baja.".
  - `frontend/src/app/access.ts`: `{ path: '/admin/priority-suggestions', screen: 'Prioridad sugerida', roles: ['ADMIN'], owner: 'P3' }`.
  - `frontend/src/app/routes.tsx`: la ruta con la página (`// P3`).
  - `frontend/src/features/identity/admin/AdminHomePage.tsx` (**P1, declarado a Nacho**): la sección "Prioridad sugerida".
  - `docs/specs/frontend/001-base-del-frontend/spec.md`: la fila de la ruta en la tabla "Rutas".
- Test que lo demuestra:
  - `frontend/src/features/lifecycle/admin/PrioritySuggestionsPage.test.tsx`: criterio 24 (nombres de las categorías activas con "Alta" o "Sin sugerencia", y la inactiva con sugerencia marcada "Inactiva" y solo "Quitar"), criterio 25 (fijar y cambiar, con el `PUT` y el aviso de éxito), criterio 26 (quitar con confirmación y el `DELETE`), criterio 27 (422 `INVALID_CATEGORY` con su texto y la recarga; 403 al cargar, fijar y quitar con "No tienes permiso."; la lista no muestra lo no guardado).
  - `frontend/src/app/navigation.test.tsx`: criterio 28 (`CITIZEN`, `OPERATOR` y `TECHNICIAN` vuelven a su inicio desde `/admin/priority-suggestions`).
  - `frontend/src/features/identity/admin/AdminHomePage.test.tsx`: criterio 28 (el acceso "Prioridad sugerida" lleva a la pantalla).
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/admin src/app src/features/identity/admin/AdminHomePage.test.tsx`
- [x] Hecho

### 11. Frontend: textos de auditoría (primero el test) — P1, declarado a Nacho
- Ficheros: `frontend/src/features/identity/admin/adminMessages.ts`: `PRIORITY_SUGGESTION_SET: 'Prioridad sugerida fijada'` y `PRIORITY_SUGGESTION_REMOVED: 'Prioridad sugerida quitada'` en `auditActions`.
- Test que lo demuestra: `AuditLogPage.test.tsx`, criterio 29: dos entradas con esas acciones se muestran con sus textos.
- Verificar: `cd frontend && npx vitest run src/features/identity/admin/AuditLogPage.test.tsx`
- [x] Hecho

### 12. Documentación de cierre
- Ficheros:
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L6 pasa a "Cerrada (spec 012): sugerencia por categoría fijada por el `ADMIN`; la predicción sigue siendo el RF20".
  - `.agents/context/domain.md`: la línea "RF10: solo prioridad manual; la asistida es predicción" pasa a "RF10: prioridad manual o asistida por una sugerencia por categoría (spec `lifecycle/012`); la predicción es el RF20, fuera de la v1".
  - `CHANGELOG.md`: `Added` (sugerencias, aceptación auditada y pantalla de administración) y `Changed` (`acceptedSuggestion` y `assisted` en el contrato).
  - La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `./mvnw -B verify` y `cd frontend && npm ci && npm run lint && npm run build && npm test`
- [x] Hecho

### 13. Prueba manual en el móvil
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (prueba de humo). Con el perfil `dev` y el frontend en un móvil (o el modo móvil del navegador): el `ADMIN` fija "Alta" para una categoría en `/admin/priority-suggestions` y la ve en la auditoría como "Prioridad sugerida fijada"; el `OPERATOR` abre "Cambiar prioridad" de una incidencia de esa categoría, pulsa "Usar la sugerida" y la guarda; el historial trae `assisted = true`; el `ADMIN` la quita y el formulario deja de mostrar el botón. Tabla del resultado en la PR.
- Resultado (2026-12-08, Playwright con el dispositivo "iPhone 13", 390 px; las capturas no van al repositorio):

  | Paso | Resultado | Captura |
  |---|---|---|
  | 1. `ADMIN` → Administración → Prioridad sugerida → fija Alta | OK: "Sin sugerencia" → "Sugerida: Alta" | 01-admin-fija-alta.png |
  | 2. `ADMIN` → Auditoría | OK: "Prioridad sugerida fijada", detalle "sin sugerencia → HIGH" | 02-admin-auditoria-fijada.png |
  | 3. `CITIZEN` crea una incidencia con GPS | OK: incidencia creada por GPS (± 10 m); un error de consola de Leaflet (nota abajo) | 03-ciudadano-crea-incidencia.png |
  | 4. `OPERATOR` → Cambiar prioridad | OK: "Sugerida: Alta" y botón "Usar la sugerida" | 04-operador-ve-sugerida.png |
  | 5. Usar la sugerida + motivo + Confirmar | OK: "Prioridad cambiada.", historial en Alta y `assisted: true` en `GET /api/v1/incidents/{id}/priority-changes` | 05-operador-guarda-asistida.png |
  | 6. `ADMIN` → Auditoría | OK: "Prioridad cambiada · sin prioridad → HIGH (asistida)" | 06-admin-auditoria-asistida.png |
  | 7. `ADMIN` quita la sugerencia | OK: "Sugerida: Alta" → "Sin sugerencia" | 07-admin-quita-sugerencia.png |
  | 8. `OPERATOR` → Cambiar prioridad | OK: sin "Sugerida" ni botón | 08-operador-sin-boton.png |

  En ningún paso hay scroll horizontal (390/390).
- Notas:
  - El error de Leaflet "Cannot read properties of undefined (reading '_leaflet_pos')" sale a veces en el mapa de "Nueva incidencia" (`LocationPicker`) al enviar justo después de "Usar mi ubicación (GPS)". Esta PR no toca ese código; queda en la issue #325.
  - El detalle de la incidencia no pinta "asistida" en el historial de prioridad, porque está fuera de alcance (spec, "Alcance"). La API lo devuelve (`assisted: true`, comprobado) y la auditoría lo muestra con "(asistida)".
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1784, Failures: 0, Errors: 0, Skipped: 0`, BUILD SUCCESS, después de los arreglos de la revisión (línea base del paso 0: 1635; la diferencia incluye lo que trajo `develop` con #291 y #292).
- [x] `npm run lint`, `npm run build` y `npm test` en verde en `frontend/`: 59 ficheros, 618 tests (línea base: 52 y 537).
- [x] Subagente `spec-verifier` con la ruta de la spec, y después `/code-review` sobre el diff.
  - `spec-verifier`: listo, los 29 criterios con su test y solo hallazgos menores.
  - `/code-review` encontró dos carreras y se han arreglado, cada una con su test:
    - Dos administradores a la vez sobre la misma categoría daban 500. Ahora `set` y `remove` toman un bloqueo consultivo de PostgreSQL por categoría (`pg_advisory_xact_lock`), sin tablas ni índices nuevos, y el segundo espera y ve lo que ha guardado el primero.
    - Al aceptar la sugerida, `requireSuggested` toma el mismo bloqueo, compartido, para que la sugerencia no cambie antes de confirmar.
    - Lo prueba `PrioritySuggestionConcurrencyIntegrationTest`.
    - Es un cambio salido de la revisión, anotado como decisión 13 de la spec: sin tablas ni índices nuevos.
  - En el frontend:
    - Un 404 al quitar recarga la lista y lo explica.
    - Si falla la recarga, no queda a la vista la lista anterior.
    - Después de un 422 de sugerencia, el formulario deja de ofrecer la sugerencia antigua.
  - Quedan sin cambiar, por estar fuera de la spec:
    - El botón "Usar la sugerida" se muestra aunque la sugerida sea la prioridad actual. El backend responde 409 `PRIORITY_UNCHANGED`, como en el cambio manual.
    - El botón sigue activo mientras se envía.
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 y 2 → `PrioritySuggestionServiceTest`, `PrioritySuggestionControllerTest`, `PrioritySuggestionIntegrationTest`
  - Criterio 3 → `PrioritySuggestionServiceTest`, `PrioritySuggestionControllerTest`
  - Criterio 4 → `PrioritySuggestionControllerTest`
  - Criterio 5 → `PrioritySuggestionServiceTest`, `PrioritySuggestionControllerTest`, `PrioritySuggestionIntegrationTest`
  - Criterio 6 → `PrioritySuggestionControllerTest`, `PrioritySuggestionIntegrationTest`
  - Criterio 7 → `PrioritySuggestionServiceTest`, `PrioritySuggestionControllerTest`
  - Criterio 8 → `PrioritySuggestionServiceTest`, `PriorityControllerTest`, `PrioritySuggestionIntegrationTest`
  - Criterio 9 → `PrioritySuggestionServiceTest`, `PrioritySuggestionIntegrationTest`
  - Criterio 10 → `PriorityControllerTest`
  - Criterio 11 → `PriorityServiceTest`, `PriorityIntegrationTest`
  - Criterio 12 → `PriorityServiceTest`, `PriorityControllerTest`, `PriorityIntegrationTest`
  - Criterio 13 → `PriorityServiceTest`, `PriorityIntegrationTest`
  - Criterio 14 → `PriorityServiceTest`, `PriorityControllerTest`, `PriorityIntegrationTest`
  - Criterio 15 → `PriorityControllerTest`
  - Criterio 16 → `PriorityServiceTest`
  - Criterio 17 → `PriorityControllerTest`, `PriorityIntegrationTest`
  - Criterio 18 → `PriorityChangeRepositoryIntegrationTest`, `PriorityIntegrationTest`
  - Criterios 19 a 23 → `PriorityForm.test.tsx`
  - Criterios 24 a 27 → `PrioritySuggestionsPage.test.tsx`
  - Criterio 28 → `navigation.test.tsx`, `AdminHomePage.test.tsx`
  - Criterio 29 → `AuditLogPage.test.tsx`
- [x] `docs/api/openapi.json` regenerado (pasos 4 y 5) y el cliente generado compila (paso 7).
- [x] `workspace.dsl` y ADR: no cambian (ni contenedores ni dependencias entre módulos nuevas).

## ¿Qué haría fallar esto?

- Un test actual de `PriorityServiceTest` o `PriorityControllerTest` que deje de compilar con la firma nueva → se adapta solo la llamada (con `null`), nunca lo que comprueba; lo detecta la compilación del paso 4.
- El `Location` de `PUT` apunta a otra ruta o el 201 sale también al sustituir → `PrioritySuggestionControllerTest` e integración (criterios 1 y 2).
- Se audita al fijar la misma sugerencia o se audita un cambio rechazado por la sugerencia → `@RecordApplicationEvents` en las integraciones (criterios 2 y 12).
- La comprobación de la sugerencia, antes de `changePriority` → `InOrder` en `PriorityServiceTest` (criterio 16).
- `LifecycleOpenApiErrorsIntegrationTest` falla porque las operaciones nuevas no documentan exactamente sus errores → se ve en el paso 5.
- Un paso cambia el contrato sin regenerar la instantánea → `OpenApiContractTest` en rojo en el comando de verificación de los pasos 4 y 5 (decisión 8).
- La instantánea regenerada trae cambios ajenos al plan → se revisa su diff en los pasos 4 y 5 antes del commit.
- Un cuerpo de `:set-priority` con `acceptedSuggestion: false` siempre rompería la expectativa actual de `StaffActionPanel.test.tsx` → la decisión 6 lo evita, y ese test sigue igual.
- Un índice nuevo por accidente → `DatabaseMigrationTest` (pasos 1 y 2).

## Riesgos y notas

- **Migraciones:** si `develop` integra otra migración posterior a `V202612061210` antes que esta PR, se renombran las dos de este plan (aún no integradas) a un instante posterior; lo vigila el protocolo de `git merge origin/develop`.
- **Instantánea OpenAPI:** se regenera dos veces (pasos 4 y 5). Si `develop` cambia `docs/api/openapi.json` mientras tanto, después del `git merge origin/develop` se vuelve a regenerar en lugar de resolver el conflicto a mano, y se revisa que solo cambie lo de este plan.
- **Cambios en P1:** `adminMessages.ts` y `AdminHomePage.tsx` son de Nacho: los revisa en la #302. No se tocan los componentes de categorías ni `adminApi.ts`; la pantalla reutiliza `listCatalog`, `Category` y `LoadState` con su permiso (decisión 7).
- **Spec `lifecycle/011` (#289):** si se integra antes, `IncidentPriorityChanged` se publica igual, sin `assisted` (decisión 10 de la spec); `setPriority` lo publica solo cuando el cambio se guarda, después de la comprobación de la sugerencia.
- **Doble petición en el formulario:** abrir "Cambiar prioridad" hace un `GET` más; si falla o tarda, el formulario funciona sin el botón (criterio 21).
- **Sugerencias de categorías dadas de baja:** se ven en la pantalla con "Inactiva" para poder quitarlas (decisión 4 de la spec).
