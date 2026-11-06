# Plan · 001 · Cambios de estado de una incidencia

Spec: [spec.md](spec.md) · Issue: **#27** (la PR de este plan lleva `Refs #27`; la última PR del build, `Closes #27`)

## Contexto

RF09 y RF12: validar, rechazar, solicitar información y llevar una incidencia hasta el cierre, dejando auditado cada cambio (quién, cuándo y por qué). La spec 001 está aprobada (PR #23), y la PR #60, ya en `develop`, cerró sus preguntas abiertas y fijó el orden del historial, quién lo consulta y la longitud del motivo. La revisión del 28-10 (#95) añadió el motivo al validar, la nota de resolución y la asignación manual (spec 002). Este plan sigue esa versión.

Este plan añade el módulo `lifecycle` con:
- La entidad `StatusChange` y la tabla `status_changes`, append-only.
- `StatusChangeService`, que exige el rol de cada acción con el mecanismo común de `identity`, comprueba el motivo y delega en `incidents` el cambio de estado.
- El evento `IncidentStatusChanged`.
- 8 endpoints: 7 acciones y el historial paginado.

No se toca el código de otros módulos. No hay dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop`

**Para comprobar de nuevo al empezar el build:** que las PR #65, #66 y #89 de `identity` estén fusionadas. Este plan da por hecho que sí.

- **`incidents` (API pública):**
  - `IncidentService.changeStatus(Long incidentId, IncidentStatus target)` → `IncidentStatusTransition(fromStatus, IncidentResponse)`. Lanza `IncidentNotFoundException` (404, `INCIDENT_NOT_FOUND`) o `InvalidStatusTransitionException` (409, `INVALID_STATUS_TRANSITION`). No comprueba quién lo pide.
  - `IncidentStatus.canTransitionTo` ya tiene la tabla de la spec 001, sin `REPORTED → REPORTED` ni `ASSIGNED → ASSIGNED`: esas dos no pasan por `changeStatus`.
  - `IncidentService.findById(Long)` devuelve `IncidentResponse`, con el `status`.
  - `IncidentService.findForCurrentUser(Long)` da 404 si la incidencia no es del usuario actual.
  - `InvalidStatusTransitionException(from, to)` es pública: `lifecycle` la puede lanzar para "solicitar información" fuera de `REPORTED`.
  - Precedente de evento: `IncidentCreated`, que se publica con `ApplicationEventPublisher` dentro de la transacción.
- **`identity` (API pública, con #65, #66 y #89):**
  - `CurrentUserService.currentUserId()` y `currentUserRoles()` → `Set<Role>`. Sin token o con un token no válido lanzan 401 (`UNAUTHENTICATED` o `INVALID_TOKEN`). Fuera de una petición HTTP (un listener), también 401.
  - `CurrentUserService.requireAnyRole(Role... roles)` (spec `identity/005`): se llama en el servicio, al empezar la acción.
    - Primero da el 401 (lo hereda de `currentUserRoles()`) y después, si el usuario no tiene ninguno de los roles, lanza `identity.ForbiddenException`: 403 `FORBIDDEN`, el 403 común de todos los módulos. El mensaje no dice qué rol hacía falta.
    - Sin roles en la llamada lanza `IllegalArgumentException` (500): es un error de programación.
    - `ADMIN` no hereda los permisos de los demás roles: si una acción la puede hacer, va en la lista.
    - Solo en métodos que llegan desde una petición HTTP: desde un listener daría siempre 401.
    - Como el rol se comprueba en el servicio, sin interceptor, un 422 de validación puede llegar antes que el 401 o el 403.
  - **Cómo se prueba** (skill `testing` y `backend-module`, sección 7 de `references/examples.md`):
    - Con `@MockitoBean CurrentUserService`, `requireAnyRole` pasa sin configurar nada. Para el 403: `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(...)`. Para el 401: el mock lanza `new UnauthenticatedException()`.
    - Que no se olvide la comprobación: `verify(currentUserService).requireAnyRole(...)` en el test del servicio.
    - Si el servicio decide según `currentUserRoles()`, hay que configurarlo: sin configurar, el mock devuelve un conjunto vacío.
    - Cada acción protegida tiene al menos tres tests: sin token (401), con un rol que no vale (403) y con el rol correcto (2xx).
- **`shared`:** `DomainException`, `CursorPage.of(...)` y `PageCursor` (token no válido → 400). El manejador de errores responde 422 `VALIDATION_ERROR` cuando falla `@Valid` o la validación de un parámetro (`@Min`/`@Max`). No traduce `ConstraintViolationException`: una validación dentro del servicio tiene que lanzar una `DomainException`.
- **Migraciones:** `V<yyyyMMddHHmm>__<modulo>_<desc>.sql`, en CRLF y ASCII. Constraints `<tabla>_pkey` y `<tabla>_<col>_check`, e índice `<tabla>_<cols>_idx`. `DatabaseMigrationTest` las comprueba.
- **Plantillas para copiar:**
  - `incidents/domain/Comment` y `CommentRepository`: fábrica sin setters, `createdAt` truncado a micros y keyset con `Limit`.
  - `CommentService`, `CommentController` y `CommentIntegrationTest`.

## Decisiones de este plan (a aprobar junto con él)

1. **La tabla de transiciones no se repite.** Qué cambio de estado es válido lo decide `IncidentService.changeStatus`. `lifecycle` solo añade lo que el enum no sabe:
   - Qué roles pueden hacer cada transición.
   - Si el motivo es obligatorio.
   - "Solicitar información", que no cambia el estado.
2. **El rol, con el mecanismo común de `identity`.** Cada acción de una persona empieza con `currentUserService.requireAnyRole(action.allowedRoles())`, con los roles de su `LifecycleAction`: 401 sin sesión y 403 `FORBIDDEN` (`identity.ForbiddenException`) sin el rol. Sin excepción propia y sin deuda. **Primero el rol y después la propiedad:** en `reopen` y en el historial, `findForCurrentUser` solo se llama si `currentUserRoles()` contiene `CITIZEN`.
3. **Sin acciones del sistema en este plan.** La asignación es manual (spec 002), así que todas las acciones llegan desde una petición y empiezan con `requireAnyRole`. La primera acción del sistema será el cierre por plazo (spec 006).
4. **"Solicitar información" no llama a `changeStatus`.** Lee el estado con `findById`. Si no es `REPORTED`, lanza `InvalidStatusTransitionException(estado, REPORTED)`. No publica el evento. La reasignación dentro de `ASSIGNED` (spec 002) seguirá el mismo camino, porque `changeStatus` rechaza el mismo estado con 409.
5. **Reabrir siendo `CITIZEN`: solo sus propias incidencias.** Después de comprobar el rol, se llama a `findForCurrentUser`, que da 404 si no es suya, igual que en `incidents`. El `OPERATOR` reabre cualquiera.
6. **El historial (spec, criterio 6 y contrato):**
   - Lo ven `OPERATOR`, `TECHNICIAN` y `ADMIN` en cualquier incidencia, y el `CITIZEN` solo en las suyas (con `findForCurrentUser`, 404 si no es suya).
   - Va **del cambio más reciente al más antiguo**, como el resto de listados de la API. El cursor usa `(createdAt, id)` descendente, igual que `CommentRepository`.
   - Página por defecto de 20, con un máximo de 100, igual que en `incidents`.
7. **`ADMIN` no hace transiciones** (recibe 403, porque no está en los roles de ninguna acción): según el enunciado gestiona usuarios y catálogos. Sí consulta el historial, porque necesita auditoría.
8. **`reason` de hasta 2000 caracteres** (`varchar(2000)`, con `@Size(max = 2000)` en la petición), el mismo límite que los comentarios de `incidents`: cuando el operador solicita información, el ciudadano contesta con un comentario.
9. **Todo en una transacción.** `changeStatus`, el guardado del `StatusChange` y la publicación del evento van en el mismo `@Transactional`: si falla una parte, no queda ninguna.
10. **Sin FK a `incidents` ni a `users`.** Son de otros módulos (ADR-0003): referencia por id.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- Comprobar que #65, #66 y #89 están en `develop`.
- Guardar este plan en `docs/specs/lifecycle/001-cambios-de-estado/plan.md`.
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho

### 1. Migración, entidad y repositorio (primero el test)
- Ficheros:
  - **`db/migration/V202610281700__lifecycle_create_status_changes.sql`:**
    - `id`, `incident_id`, `actor_id`, `from_status`, `to_status`, `reason varchar(2000)` nullable y `created_at`. Sin `updated_at`.
    - Las `CHECK` de los estados y el índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)`.
    - Una cabecera que explique por qué no hay FK (ADR-0003).
  - **`lifecycle/domain/StatusChange.java`:** entidad sin setters, con la fábrica `StatusChange.record(incidentId, actorId, from, to, reason, createdAt)`.
  - **`lifecycle/domain/StatusChangeRepository.java`:** primera página y página siguiente por keyset descendente con `Limit`, copiados de `CommentRepository`. Sin métodos de borrar ni actualizar propios.
- Test que lo demuestra:
  - **`lifecycle/domain/StatusChangeTest`:** la fábrica guarda todos los campos, trunca `createdAt` a micros, no tiene setters y acepta `reason` nulo.
  - **En `DatabaseMigrationTest`:**
    - `status_changes` sin FK.
    - Las `CHECK` de `from_status` y `to_status` rechazan un valor que no está en `IncidentStatus`.
    - Índice `(incident_id, created_at DESC, id DESC)`.
  - **`lifecycle/domain/StatusChangeRepositoryIntegrationTest`** (Testcontainers):
    - Guarda y recupera.
    - La primera página y la página después de un cursor vuelven del más reciente al más antiguo.
    - Con el mismo `created_at`, desempata por `id`.
    - La consulta aplica `Limit`.
- Verificar: `./mvnw -Dtest='StatusChangeTest,StatusChangeRepositoryIntegrationTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [x] Hecho

### 2. Reglas propias de `lifecycle`: rol y motivo (primero el test)
- Ficheros: `lifecycle/LifecycleAction.java`, un enum con `VALIDATE`, `REJECT`, `REQUEST_INFO`, `START`, `RESOLVE`, `CLOSE` y `REOPEN`. Cada valor lleva su estado destino, sus roles permitidos (los que se pasan a `requireAnyRole`) y si el motivo es obligatorio. **No** lleva el estado de origen: eso lo decide `IncidentStatus`.
- Test que lo demuestra: `lifecycle/LifecycleActionTest`, unitario:
  - Para cada una de las 7 acciones: qué roles la permiten, si el motivo es obligatorio y el estado destino. Debe coincidir con la tabla de la spec.
  - `ADMIN` no tiene ninguna.
- Verificar: `./mvnw -Dtest=LifecycleActionTest test`
- [x] Hecho

### 3. Servicio y evento (primero el test)
- Ficheros (raíz de `lifecycle`, API pública):
  - `IncidentStatusChanged.java`: `record(Long incidentId, IncidentStatus fromStatus, IncidentStatus toStatus, Long actorId, Instant occurredAt)`.
  - `StatusChangeResponse.java`: el record de la spec.
  - `StatusChangeService.java`: una operación por acción más `history(incidentId, pageSize, pageToken)`. Todas empiezan con `requireAnyRole` (decisión 2) y son `@Transactional`; el historial, `readOnly`.
- Test que lo demuestra: `lifecycle/StatusChangeServiceTest`, con Mockito: `IncidentService`, `CurrentUserService`, `StatusChangeRepository` y `ApplicationEventPublisher`.
  - **Validar desde `REPORTED`** (criterio 1): llama a `changeStatus(id, VALIDATED)`, guarda un `StatusChange` con el actor del token y el motivo, y publica `IncidentStatusChanged`.
  - **Validar o rechazar sin motivo** (criterio 2): lo rechaza la API con `@Valid` (paso 4), con el 422 `VALIDATION_ERROR` de `shared`. El servicio no lo vuelve a comprobar.
  - **Rechazar desde `VALIDATED` con motivo** (criterio 3): guarda el motivo y publica el evento.
  - **Resolver con nota** (criterio 7): llama a `changeStatus(id, RESOLVED)` y guarda la nota en `reason`.
  - **Transición no permitida** (criterio 4): si `changeStatus` lanza 409, se propaga y no se guarda ni se publica nada.
  - **Solicitar información** (criterio 5):
    - En `REPORTED`: guarda `REPORTED → REPORTED` con el motivo, no llama a `changeStatus` y no publica el evento.
    - En otro estado: 409.
  - **El rol de cada acción:**
    - Parametrizado por acción: `verify(currentUserService).requireAnyRole(<roles de su LifecycleAction>)`, antes de tocar nada.
    - 403: `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(...)` → se propaga sin llamar a `changeStatus`, sin guardar y sin publicar.
    - 401: el mock lanza `UnauthenticatedException` → se propaga sin tocar nada.
  - **Reabrir:** con `currentUserRoles()` configurado. Como `CITIZEN`, pasa por `findForCurrentUser` después de `requireAnyRole` (404 si no es suya). Como `OPERATOR`, sin esa comprobación.
  - **Historial:** primera página y página con token (criterio 6, en la unidad), con `currentUserRoles()` configurado. El `CITIZEN` pasa por `findForCurrentUser`; `OPERATOR`, `TECHNICIAN` y `ADMIN`, no. Un token que no se puede leer da 400.
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,ModularityTests' test`
- [x] Hecho

### 4. Controlador (primero el test)
- Ficheros:
  - `lifecycle/web/StatusChangeRequest.java`: `record(@NotBlank @Size(max = 2000) String reason)`.
  - `lifecycle/web/IncidentLifecycleController.java`: los 8 endpoints de la spec. `:start` y `:close` sin cuerpo; `:validate`, `:reject`, `:request-info`, `:resolve` y `:reopen` con `StatusChangeRequest`.
- Test que lo demuestra: `lifecycle/web/IncidentLifecycleControllerTest`, con `@WebMvcTest` y `@MockitoBean StatusChangeService`:
  - Parametrizado por los 8 endpoints, los tres casos de la guía:
    - 2xx con el rol correcto: las 7 acciones devuelven 200 con `IncidentResponse`, y el historial, 200 con `CursorPage`.
    - 401: el servicio lanza `UnauthenticatedException` → 401 `UNAUTHENTICATED` en ProblemDetail.
    - 403: el servicio lanza `ForbiddenException` → 403 `FORBIDDEN` en ProblemDetail.
  - `:validate`, `:reject`, `:request-info`, `:resolve` y `:reopen` sin motivo o con un motivo en blanco → 422 `VALIDATION_ERROR`, sin llamar al servicio. Con 2001 caracteres, también 422; con 2000, 200.
  - El servicio lanza 404 o 409 → el código y el `code` correctos en ProblemDetail.
  - El historial con `pageSize` 0 o 101 → 422 `VALIDATION_ERROR`, sin llamar al servicio. Por defecto pasa 20 y `null`.
  - `PUT` y `DELETE` sobre `/status-changes` → 405 (criterio 6: el historial no se edita).
- Verificar: `./mvnw -Dtest=IncidentLifecycleControllerTest test`
- [x] Hecho

### 5. Integración de punta a punta
- Ficheros: solo los tests de este paso.
- Test que lo demuestra: `lifecycle/StatusChangeIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc` y Testcontainers. Las incidencias se crean con `IncidentService` o `JdbcTemplate`.
  - **Usuario y rol:** `@MockitoBean CurrentUserService` con una función auxiliar del test, `asUser(id, Role)`, que configura `currentUserId()` y `currentUserRoles()`, y `requireAnyRole` con un `doAnswer` que se comporta como el real: `ForbiddenException` si ningún rol coincide. Sin esa función, el mock dejaría pasar cualquier rol y los 403 no probarían nada. `lifecycle` no puede generar tokens (`JwtTokenService` es interno de `identity`); el mecanismo real del JWT ya lo prueba `RequireRoleIntegrationTest` en `identity`.
  - Los 7 criterios de la spec, pasando por HTTP, el servicio y la base de datos.
  - El evento se publica en las transiciones reales y no en "solicitar información" (con `@RecordApplicationEvents`).
  - Si falla el guardado del `StatusChange`, el estado de la incidencia no cambia (decisión 9).
  - El `CITIZEN` no ve el historial de una incidencia ajena (404); el `ADMIN` lo ve y no puede hacer ninguna transición (403 `FORBIDDEN`), y el estado no cambia.
- Verificar: `./mvnw -Dtest=StatusChangeIntegrationTest test`
- [x] Hecho

### 6. Deuda y CHANGELOG
- Ficheros:
  - `docs/specs/lifecycle/deuda-tecnica.md`: ver ese fichero: D-L1 y D-L2 cerradas, y D-L4 a D-L7 nuevas (#95).
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`: las 7 acciones y el historial de cambios de estado (RF09, RF12), con el evento `IncidentStatusChanged` y la migración `status_changes`.
- Test que lo demuestra: ninguno (solo documentación).
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: 860 tests, 0 fallos, `BUILD SUCCESS` (línea base de `develop`: 776; `ModularityTests` y `OpenApiContractTest` en verde).
- [x] Prueba manual con el perfil `dev`:
  - Iniciar sesión como `operador@urbanpulse.dev` y como `ciudadano@urbanpulse.dev`.
  - Validar con motivo (200), rechazar sin motivo (422 `VALIDATION_ERROR`), validar como ciudadano (403 `FORBIDDEN`) y ver el historial como ciudadano dueño (200, una fila `REPORTED → VALIDATED` con el operador como actor). Sin token, 401. Hecho con curl contra el perfil `dev` y una base de datos PostgreSQL de prueba.
- [x] Subagente `spec-verifier` con la ruta de la spec.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (validar desde `REPORTED`) → `StatusChangeServiceTest.validate_fromReported_changesStatusSavesChangeAndPublishesEvent`, `IncidentLifecycleControllerTest.action_withValidRequest_returns200WithIncident`, `StatusChangeIntegrationTest.validate_fromReportedWithReason_changesStatusAndRecordsChange`
  - Criterio 2 (validar o rechazar sin motivo → 422, sin `StatusChange`) → `IncidentLifecycleControllerTest.actionWithReason_withInvalidReason_returns422WithoutCallingService`, `StatusChangeIntegrationTest.validateOrReject_withoutReason_returns422AndRecordsNothing`
  - Criterio 3 (rechazar desde `VALIDATED` con motivo) → `StatusChangeServiceTest.reject_fromValidatedWithReason_savesReasonAndPublishesEvent`, `StatusChangeIntegrationTest.reject_fromValidatedWithReason_changesStatusAndRecordsReason`
  - Criterio 4 (`RESOLVED → IN_PROGRESS` → 409) → `StatusChangeServiceTest.transition_notAllowed_propagates409AndSavesAndPublishesNothing`, `StatusChangeIntegrationTest.start_fromResolved_returns409AndKeepsStatus`
  - Criterio 5 (solicitar información sin cambiar el estado) → `StatusChangeServiceTest.requestInfo_inReported_savesSameStatusAndPublishesOnlyInformationRequested`, `StatusChangeIntegrationTest.requestInfo_inReported_recordsSameStatusWithoutChangingIt`
  - Criterio 6 (historial del más reciente al más antiguo y sin editar) → `StatusChangeRepositoryIntegrationTest.findFirstPageAndAfter_withSeveralChanges_returnNewestFirst`, `IncidentLifecycleControllerTest.history_withPutOrDelete_returns405`, `StatusChangeIntegrationTest.history_afterSeveralChanges_returnsNewestFirstAcrossPages`
  - Criterio 7 (resolver sin nota → 422; con nota, queda en `reason`) → `StatusChangeServiceTest.resolve_withNote_savesNoteAsReason`, `IncidentLifecycleControllerTest.actionWithReason_withInvalidReason_returns422WithoutCallingService`, `StatusChangeIntegrationTest.resolve_withoutNote_returns422AndWithNoteRecordsIt`
- [x] `docs/api/openapi.json`: existe desde la #101 y se ha regenerado en esta PR con los 8 endpoints.
- [x] `workspace.dsl` y ADR (no aplica): `workspace.dsl` ya tiene el componente `lifecycle`, el modelo no dibuja entidades y ningún ADR cambia.
- [x] La spec pasa a `estado: implementada`.

## ¿Qué haría fallar esto?

- Riesgo 1: se repite la tabla de transiciones y se desincroniza con la de `incidents` (`LifecycleAction` no tiene estado de origen) → se detecta con el criterio 4, que prueba el 409 contra el `changeStatus` real.
- Riesgo 2: cambia el estado pero no queda auditado, o al revés (todo va en una transacción) → se detecta con el test de integración con fallo forzado.
- Riesgo 3: "solicitar información" cambia el estado o publica el evento → se detecta con el criterio 5 y `@RecordApplicationEvents`.
- Riesgo 4: un ciudadano valida o ve historiales ajenos, o una acción se olvida de `requireAnyRole` → se detecta con los tests de 403 y de 404, y con `verify(...).requireAnyRole(...)` en el test del servicio.
- Riesgo 5: una acción del sistema llama a `requireAnyRole` o a `currentUserId()` desde una tarea programada, y daría siempre 401 → se detecta con el test de la spec 006.
- Riesgo 6: `lifecycle` usa clases internas de `incidents` o de `identity` → se detecta con `ModularityTests`.
- Riesgo 7: la migración no pasa `validate` → se detecta con `BackendApplicationTest` en el paso 1.
- Riesgo 8: #65, #66 o #89 no se han fusionado → se detecta en el paso 0, antes de empezar.

## Riesgos y notas

- **Acciones del sistema (spec 006):** el cierre por plazo llega desde una tarea programada, sin petición HTTP. Qué actor guarda lo decide esa spec (decisión 3).
- **Solo resuelve el técnico que aceptó:** necesita `Assignment`, así que la comprobación llega con la spec 002. Hasta entonces `:resolve` admite cualquier `TECHNICIAN`; sin `:assign` ninguna incidencia llega a `ASSIGNED`.
- **Los listeners de #32 no pueden usar `currentUserId()`:** el evento ya lleva `actorId`.
- **"Solicitar información" y `InformationRequested`:** la spec 003 (#87) hará que esta acción publique `InformationRequested`. No es de este plan; lo que aquí se dice es que no publica `IncidentStatusChanged`.
- **Se puede repartir en varias PR** (por ejemplo, pasos 1-2, 3 y 4-6), todas con `Refs #27` salvo la última, con `Closes #27`.