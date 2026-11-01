# Plan · lifecycle/004 · Prioridad manual de una incidencia

Spec: [spec.md](spec.md) · Issue: **#58** (una sola PR con plan, código, tests y documentación, `Closes #58`) · Toca `incidents` (P2): lo revisa `@fernan92005`

## Contexto

RF10: el operador fija y cambia la prioridad de una incidencia, y queda constancia de quién, cuándo y por qué. Hoy `Incident.priority` es un texto libre que nadie escribe. La spec 004 pasa a `aprobada` con este plan.

Este plan añade:
- En `incidents` (P2): el enum `IncidentPriority`, `Incident.changePriority`, `IncidentService.changePriority` con el mismo bloqueo de fila que `changeStatus`, dos excepciones 409 y la migración de la columna `priority`.
- En `lifecycle`: la entidad `PriorityChange` y la tabla `priority_changes`, `PriorityService` (fijar y consultar el historial), la auditoría `INCIDENT_PRIORITY_CHANGED` y 2 endpoints.

No hay dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop` (`38b45fc`)

- **`incidents`:**
  - `IncidentService.changeStatus` es `@Transactional` y lee con el privado `lockForUpdate`: 404 `INCIDENT_NOT_FOUND` y 409 `INCIDENT_LOCKED` si la espera de 3 s se agota (#114).
  - `Incident.priority` es un `String` sin `@Column`, y la columna `priority varchar(255)` no tiene `CHECK`. Nada la escribe.
  - `IncidentStatus.isFinal()`: `REJECTED` y `CLOSED`.
  - Todos los tests que construyen `IncidentResponse` pasan `null` como prioridad, y ninguno comprueba `$.priority`.
- **`shared`:** `AuditableAction.of(actorId, action, resourceType, resourceId, detail, occurredAt)`. Un valor de enum inexistente en el JSON da 400 `MALFORMED_REQUEST`, y `@Valid` da 422 `VALIDATION_ERROR`.
- **`identity`:** `requireAnyRole`, `currentUserId()` y `ForbiddenException`, como en las specs 001 y 002.
- **Frontend:** cuando se escribió este plan no generaba tipos desde `openapi.json`, así que el cambio de esquema no le afectó. Hoy sí los genera (`npm run generate:api`, antes de cada `dev`, `build` y `test`).
- **Migraciones:** la última de `develop` es `V202610292254`; la #119, sin fusionar, añade `V202610301000`. Las de este plan van después de las dos.

## Decisiones de este plan (a aprobar junto con él)

1. **`changePriority` con el bloqueo de fila de `changeStatus`.**
   - `IncidentService.changePriority` es `@Transactional` (REQUIRED) y lee con `lockForUpdate`.
   - Se une a la transacción de `PriorityService`, así que el bloqueo dura hasta su commit, y dos cambios simultáneos se ejecutan uno detrás de otro.
   - Por eso la D-L14 que preveía la spec no se abre.
2. **Las reglas en la entidad.** `Incident.changePriority(priority, changedAt)` comprueba primero el estado final (409 `INCIDENT_NOT_ACCEPTING_PRIORITY`) y después la prioridad repetida (409 `PRIORITY_UNCHANGED`). Así el estado final gana aunque la prioridad pedida sea la misma (criterio 5).
3. **Orden de errores** (decisión 10 de la spec): `@Valid` y JSON (422 y 400) → `requireAnyRole(OPERATOR)` (401 y 403) → `changePriority` (404, 409 `INCIDENT_LOCKED`, 409 estado final, 409 sin cambio).
4. **Una transacción** en `PriorityService.setPriority`: `changePriority`, el guardado del `PriorityChange` y la publicación de la auditoría. Si falla el guardado, la prioridad no cambia (criterio 8).
5. **Auditoría:** `AuditableAction` con la acción `INCIDENT_PRIORITY_CHANGED`, el tipo `INCIDENT` y el id de la incidencia. El detalle es `sin prioridad → HIGH` o `MEDIUM → URGENT`, sin el motivo. Se publica tras guardar el `PriorityChange` y nunca si el cambio se rechaza.
6. **Historial:** `requireAnyRole(OPERATOR, TECHNICIAN, ADMIN)` → token (400 `INVALID_PAGE_TOKEN`) → `IncidentService.findById` (404) → keyset `(created_at, id)` descendente, como `StatusChangeRepository`.
7. **`PriorityService` y `PriorityController`** nuevos; `LifecycleAction` y `IncidentLifecycleController` no cambian.
8. **Instantánea OpenAPI en el paso 7:** entre los pasos 1 y 7, `OpenApiContractTest` está en rojo a propósito.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde, salvo `OpenApiContractTest` entre los pasos 1 y 7. En Windows, `mvnw.cmd`.

### 0. Preparación
- Rama `feature/lifecycle-manual-priority` desde `develop` actualizado.
- `./mvnw -B verify` como línea base: anotar el número de tests.
- Este plan y la spec en `estado: aprobada`, con las decisiones 7 y 8, la deuda y el contrato al día (bloqueo de fila, sin D-L14, 409 `INCIDENT_LOCKED`).
- [x] Hecho

### 1. `incidents`: enum, reglas de la entidad y migración (primero el test) — P2
- **Tests:**
  - `incidents/domain/IncidentTest`:
    - `changePriority` guarda la prioridad nueva y actualiza `updatedAt`;
    - en `REJECTED` o `CLOSED`, `IncidentNotAcceptingPriorityException`, aunque la prioridad sea la misma;
    - con la misma prioridad, `PriorityUnchangedException`.
  - En `DatabaseMigrationTest`: la `CHECK` `incidents_priority_check` admite los cuatro valores de `IncidentPriority` y rechaza otro.
- **Ficheros:**
  - `incidents/IncidentPriority.java`
  - `incidents/PriorityUnchangedException.java`
  - `incidents/IncidentNotAcceptingPriorityException.java`
  - `incidents/domain/Incident.java`: `priority` como `IncidentPriority`, con `@Enumerated(STRING)` y `@Column(length = 20)`, y `changePriority`.
  - `incidents/IncidentResponse.java`: `IncidentPriority priority`.
  - `db/migration/V202610301500__incidents_priority_as_enum.sql`
- **Verificar:** `./mvnw -Dtest='IncidentTest,DatabaseMigrationTest,BackendApplicationTest,IncidentServiceTest,IncidentControllerTest' test`
- [x] Hecho

### 2. `incidents`: `IncidentService.changePriority` con bloqueo de fila (primero el test) — P2
- **Tests:**
  - `IncidentServiceTest`: devuelve la prioridad anterior y la incidencia con la nueva, y da 404 si no existe.
  - `IncidentLockIntegrationTest`: mientras otra transacción tiene la fila, `changePriority` espera; al confirmarse la primera, lee el `oldPriority` confirmado.
- **Ficheros:** `incidents/IncidentPriorityChange.java` e `incidents/IncidentService.java` (`changePriority`).
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,IncidentLockIntegrationTest,ModularityTests' test`
- [x] Hecho

### 3. `lifecycle`: migración, entidad y repositorio (primero el test)
- **Tests:**
  - `lifecycle/domain/PriorityChangeTest`: la fábrica guarda los campos, admite `oldPriority` nulo, trunca a micros y no tiene setters.
  - En `DatabaseMigrationTest`:
    - `priority_changes` no tiene FK;
    - solo `old_priority` admite nulos;
    - las dos `CHECK` admiten los cuatro valores;
    - el índice `(incident_id, created_at DESC, id DESC)`.
  - `lifecycle/domain/PriorityChangeRepositoryIntegrationTest`: primera página y siguiente, del más reciente al más antiguo, con desempate por `id` y `Limit`.
- **Ficheros:** `db/migration/V202610301510__lifecycle_create_priority_changes.sql`, `lifecycle/domain/PriorityChange.java` y `lifecycle/domain/PriorityChangeRepository.java`.
- **Verificar:** `./mvnw -Dtest='PriorityChangeTest,PriorityChangeRepositoryIntegrationTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [x] Hecho

### 4. `PriorityService` (primero el test)
- **Test:** `lifecycle/PriorityServiceTest`, con Mockito:
  - criterio 1: sin prioridad → `HIGH`. Guarda el `PriorityChange` con el actor, `oldPriority` nulo, `HIGH` y el motivo, y publica la auditoría `sin prioridad → HIGH`, con `InOrder` guardar → publicar;
  - criterio 2: `MEDIUM → URGENT`, con el detalle `MEDIUM → URGENT`;
  - `InOrder` rol → `changePriority`; 401 y 403 sin llamar a `changePriority`, sin guardar y sin publicar (criterio 6);
  - criterios 4, 5 y 9: los 409 de `changePriority` se propagan sin guardar ni publicar;
  - criterio 7: el historial se pide con `OPERATOR`, `TECHNICIAN` y `ADMIN`; el 403 del `CITIZEN` llega sin leer nada, la incidencia que no existe da 404 y un token ilegible da 400.
- **Ficheros (raíz de `lifecycle`):** `PriorityService.java` y `PriorityChangeResponse.java`.
- **Verificar:** `./mvnw -Dtest='PriorityServiceTest,ModularityTests' test`
- [x] Hecho

### 5. Controlador (primero el test)
- **Test:** `lifecycle/web/PriorityControllerTest`, con `@WebMvcTest`:
  - 200 con `IncidentResponse` y `priority` en el JSON;
  - criterio 3, un test por caso, todos sin llamar al servicio: sin motivo, motivo en blanco y motivo de 2001 caracteres dan 422 `VALIDATION_ERROR`; sin prioridad, también 422; con `"BANANA"`, 400 `MALFORMED_REQUEST`;
  - los errores del servicio: 401, 403 `FORBIDDEN`, 404, 409 `PRIORITY_UNCHANGED`, `INCIDENT_NOT_ACCEPTING_PRIORITY` e `INCIDENT_LOCKED`;
  - historial: 200 con `CursorPage`, por defecto 20 y `null`, `pageSize` 0 o 101 da 422, y 400, 403 y 404.
- **Ficheros:** `lifecycle/web/SetPriorityRequest.java` y `lifecycle/web/PriorityController.java`.
- **Verificar:** `./mvnw -Dtest=PriorityControllerTest test`
- [x] Hecho

### 6. Integración de punta a punta
- **Test:** `lifecycle/PriorityIntegrationTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers, `@RecordApplicationEvents` y el helper `asUser(id, Role)` de `StatusChangeIntegrationTest`):
  - criterios 1 y 2 por HTTP y en la base de datos;
  - criterio 4;
  - criterio 5: en `REJECTED` y en `CLOSED`, con la misma prioridad que ya tiene;
  - criterio 6: 401, 403 a `CITIZEN`, `TECHNICIAN` y `ADMIN`, y 404; nada cambia;
  - criterio 7: el historial del más reciente al más antiguo y paginado, el 403 del ciudadano y el 404;
  - criterio 8: con `CHECK (false) NOT VALID` temporal en `priority_changes`, la petición da 500 y la prioridad no cambia;
  - criterio 9: la auditoría se publica en los cambios y no en los rechazos (409 y 422);
  - criterio 10: la incidencia recién creada tiene `priority` nula en `GET /api/v1/incidents/{id}`.
- **Verificar:** `./mvnw -Dtest=PriorityIntegrationTest test`
- [x] Hecho

### 7. Instantánea OpenAPI
- `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. Solo deben cambiar:
  - `IncidentResponse.priority`, que pasa a enum;
  - los 2 endpoints nuevos;
  - los esquemas `SetPriorityRequest`, `PriorityChangeResponse` y `CursorPagePriorityChangeResponse`.
- **Verificar:** `./mvnw -Dtest=OpenApiContractTest test`
- [x] Hecho

### 8. Documentación de cierre
- `CHANGELOG.md` (`Added` y `Changed`).
- La spec pasa a `estado: implementada` y este plan queda con los pasos marcados.
- **Verificar:** `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1084, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (línea base en `develop`: 1017).
- [x] Prueba de humo con el perfil `dev`: 12 de 12 pasos como se esperaba (tabla en la PR).
- [x] Subagente `spec-verifier` con la ruta de la spec: LISTO, sin hallazgos que corregir.
- [x] Cada criterio de aceptación tiene su test:

| # | Criterio | Tests |
|---|---|---|
| 1 | Sin prioridad → `HIGH`, con `PriorityChange` | `IncidentTest`, `PriorityServiceTest`, `PriorityIntegrationTest` |
| 2 | `MEDIUM → URGENT` | `PriorityServiceTest`, `PriorityIntegrationTest` |
| 3 | Petición no válida → 422; valor inexistente → 400 | `PriorityControllerTest` |
| 4 | Misma prioridad → 409 `PRIORITY_UNCHANGED` | `IncidentTest`, `PriorityServiceTest`, `PriorityIntegrationTest` |
| 5 | Estado final → 409 `INCIDENT_NOT_ACCEPTING_PRIORITY`, aunque se repita la prioridad | `IncidentTest`, `PriorityIntegrationTest` |
| 6 | 401; 403 a `CITIZEN`, `TECHNICIAN` y `ADMIN`; 404 | `PriorityServiceTest`, `PriorityControllerTest`, `PriorityIntegrationTest` |
| 7 | Historial del más reciente al más antiguo; 403 al ciudadano; 404 | `PriorityChangeRepositoryIntegrationTest`, `PriorityServiceTest`, `PriorityControllerTest`, `PriorityIntegrationTest` |
| 8 | Si falla el guardado, la prioridad no cambia | `PriorityIntegrationTest` |
| 9 | Auditoría solo en los cambios confirmados | `PriorityServiceTest`, `PriorityIntegrationTest` |
| 10 | Incidencia recién creada sin prioridad | `IncidentTest` (ya existente), `PriorityIntegrationTest` |

- [x] `docs/api/openapi.json` regenerado (paso 7): `priority` pasa a enum, y se añaden 2 endpoints y 3 esquemas.
- [x] `workspace.dsl`: ya tiene los componentes `incidents` y `lifecycle`; no aplica.
- [x] La spec pasa a `estado: implementada`.

## ¿Qué haría fallar esto?

- **La prioridad cambia sin dejar `PriorityChange`:** una sola transacción (criterio 8, con la `CHECK (false)`).
- **Dos cambios simultáneos guardan un `oldPriority` falso:** `lockForUpdate` (test en `IncidentLockIntegrationTest`).
- **Un estado final con la misma prioridad da `PRIORITY_UNCHANGED`:** el orden de las comprobaciones en la entidad (criterio 5).
- **Se audita un rechazo:** criterio 9.
- **`IncidentPriority` gana un valor sin migración:** `DatabaseMigrationTest` compara las `CHECK` con el enum.
- **`lifecycle` usa clases internas de `incidents`:** `ModularityTests`.

## Riesgos y notas

- **Cambios en `incidents` (P2), los revisa `@fernan92005`:** el enum, las dos excepciones, `Incident.changePriority`, `IncidentService.changePriority`, `IncidentPriorityChange`, el tipo de `IncidentResponse.priority`, la migración y los tests de `IncidentTest`, `IncidentServiceTest`, `IncidentLockIntegrationTest` y `DatabaseMigrationTest`. Ningún test existente cambia: todos pasaban `null` como prioridad.
- **Contrato:** `IncidentResponse.priority` pasa a un enum en OpenAPI. El JSON sigue siendo un texto o `null`.
- **La #119 no está en `develop`:** si entra antes, los conflictos son triviales (`CHANGELOG.md`, `openapi.json` y el final de `DatabaseMigrationTest`).
