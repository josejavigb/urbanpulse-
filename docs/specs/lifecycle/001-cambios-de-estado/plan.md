# Plan · lifecycle/001 · Cambios de estado de una incidencia

Spec: [spec.md](spec.md) · Issue: **#27** (la PR de este plan lleva `Refs #27`; la última PR del build, `Closes #27`)

## Contexto

RF09 y RF12: validar, rechazar, solicitar información y llevar una incidencia hasta el cierre, dejando auditado cada cambio (quién, cuándo y por qué). La spec 001 está aprobada (PR #23). Este plan sigue la versión de la spec de la PR #60, que cierra sus preguntas abiertas y fija el orden del historial, quién lo consulta y la longitud del motivo: **se fusiona después de #60**.

Este plan añade el módulo `lifecycle` con:
- La entidad `StatusChange` y la tabla `status_changes`, append-only.
- `StatusChangeService`, que aplica las reglas propias de `lifecycle` (rol y motivo) y delega en `incidents` el cambio de estado.
- El evento `IncidentStatusChanged`.
- 8 endpoints: 7 acciones y el historial paginado.

No se toca el código de otros módulos. No hay dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop`

**Para comprobar de nuevo al empezar el build:** que las PR #65 y #66 de `identity` estén fusionadas. Este plan da por hecho que sí.

- **`incidents` (API pública):**
  - `IncidentService.changeStatus(Long incidentId, IncidentStatus target)` → `IncidentStatusTransition(fromStatus, IncidentResponse)`. Lanza `IncidentNotFoundException` (404, `INCIDENT_NOT_FOUND`) o `InvalidStatusTransitionException` (409, `INVALID_STATUS_TRANSITION`). No comprueba quién lo pide.
  - `IncidentStatus.canTransitionTo` ya tiene la tabla de la spec 001, sin `REPORTED → REPORTED`.
  - `IncidentService.findById(Long)` devuelve `IncidentResponse`, con el `status`.
  - `IncidentService.findForCurrentUser(Long)` da 404 si la incidencia no es del usuario actual.
  - `InvalidStatusTransitionException(from, to)` es pública: `lifecycle` la puede lanzar para "solicitar información" fuera de `REPORTED`.
  - Precedente de evento: `IncidentCreated`, que se publica con `ApplicationEventPublisher` dentro de la transacción.
- **`identity` (API pública, con #65 y #66):**
  - `CurrentUserService.currentUserId()` y `currentUserRoles()` → `Set<Role>`. Sin token o con un token no válido lanzan 401 (`UNAUTHENTICATED` o `INVALID_TOKEN`).
  - Todavía no hay nada común para el 403: llega con #42.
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
2. **El 403, ya, con una excepción propia de `lifecycle`.** `currentUserRoles()` existe, así que el rol se comprueba desde el principio: sin esto, cualquier usuario con sesión podría validar o cerrar incidencias. Si el rol no vale, se lanza `TransitionForbiddenException` (403, `FORBIDDEN`), que extiende `DomainException`. Se registra como deuda y se sustituye por el mecanismo común cuando llegue #42.
3. **"Solicitar información" no llama a `changeStatus`.** Lee el estado con `findById`. Si no es `REPORTED`, lanza `InvalidStatusTransitionException(estado, REPORTED)`. No publica el evento.
4. **Reabrir siendo `CITIZEN`: solo sus propias incidencias.** Antes de `changeStatus` se llama a `findForCurrentUser`, que da 404 si no es suya, igual que en `incidents`. El `OPERATOR` reabre cualquiera.
5. **El historial (spec, criterio 6 y contrato, tras #60):**
   - Lo ven `OPERATOR`, `TECHNICIAN` y `ADMIN` en cualquier incidencia, y el `CITIZEN` solo en las suyas (con `findForCurrentUser`, 404 si no es suya).
   - Va **del cambio más reciente al más antiguo**, como el resto de listados de la API. El cursor usa `(createdAt, id)` descendente, igual que `CommentRepository`.
   - Página por defecto de 20, con un máximo de 100, igual que en `incidents`.
6. **`ADMIN` no hace transiciones** (recibe 403): según el enunciado gestiona usuarios y catálogos. Sí consulta el historial, porque necesita auditoría.
7. **`reason` de hasta 2000 caracteres** (`varchar(2000)`, con `@Size(max = 2000)` en la petición), el mismo límite que los comentarios de `incidents`: cuando el operador solicita información, el ciudadano contesta con un comentario.
8. **Todo en una transacción.** `changeStatus`, el guardado del `StatusChange` y la publicación del evento van en el mismo `@Transactional`: si falla una parte, no queda ninguna.
9. **Sin FK a `incidents` ni a `users`.** Son de otros módulos (ADR-0003): referencia por id.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

### 0. Preparación
- Comprobar que #65, #66 y #60 están en `develop`.
- `./mvnw -B verify` como línea base: anotar el número de tests.
- Guardar este plan en `docs/specs/lifecycle/001-cambios-de-estado/plan.md`.
- [ ] Hecho

### 1. Migración, entidad y repositorio (primero el test)
- **Tests primero:**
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
- **Ficheros:**
  - **`db/migration/V<yyyyMMddHHmm>__lifecycle_create_status_changes.sql`:**
    - `id`, `incident_id`, `actor_id`, `from_status`, `to_status`, `reason varchar(2000)` nullable y `created_at`. Sin `updated_at`.
    - Las `CHECK` de los estados y el índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)`.
    - Una cabecera que explique por qué no hay FK (ADR-0003).
  - **`lifecycle/domain/StatusChange.java`:** entidad sin setters, con la fábrica `StatusChange.record(incidentId, actorId, from, to, reason, createdAt)`.
  - **`lifecycle/domain/StatusChangeRepository.java`:** primera página y página siguiente por keyset descendente con `Limit`, copiados de `CommentRepository`. Sin métodos de borrar ni actualizar propios.
- **Verificar:** `./mvnw -Dtest='StatusChangeTest,StatusChangeRepositoryIntegrationTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [ ] Hecho

### 2. Reglas propias de `lifecycle`: rol y motivo (primero el test)
- **Test:** `lifecycle/LifecycleActionTest`, unitario:
  - Para cada una de las 7 acciones: qué roles la permiten, si el motivo es obligatorio y el estado destino. Debe coincidir con la tabla de la spec.
  - `ADMIN` no tiene ninguna.
- **Ficheros:** `lifecycle/LifecycleAction.java`, un enum con `VALIDATE`, `REJECT`, `REQUEST_INFO`, `START`, `RESOLVE`, `CLOSE` y `REOPEN`. Cada valor lleva su estado destino, sus roles permitidos y si el motivo es obligatorio. **No** lleva el estado de origen: eso lo decide `IncidentStatus`.
- **Verificar:** `./mvnw -Dtest=LifecycleActionTest test`
- [ ] Hecho

### 3. Servicio y evento (primero el test)
- **Test:** `lifecycle/StatusChangeServiceTest`, con Mockito: `IncidentService`, `CurrentUserService`, `StatusChangeRepository` y `ApplicationEventPublisher`.
  - **Validar desde `REPORTED`** (criterio 1): llama a `changeStatus(id, VALIDATED)`, guarda un `StatusChange` con el actor del token y `reason` nulo, y publica `IncidentStatusChanged`.
  - **Rechazar sin motivo** (criterio 2): lanza `ReasonRequiredException` (422) sin llamar a `changeStatus` y sin guardar nada. La API ya lo para con `@Valid`; esto es la defensa del servicio.
  - **Rechazar desde `VALIDATED` con motivo** (criterio 3): guarda el motivo y publica el evento.
  - **Transición no permitida** (criterio 4): si `changeStatus` lanza 409, se propaga y no se guarda ni se publica nada.
  - **Solicitar información** (criterio 5):
    - En `REPORTED`: guarda `REPORTED → REPORTED` con el motivo, no llama a `changeStatus` y no publica el evento.
    - En otro estado: 409.
  - **Rol que no vale:** 403 sin tocar nada. Parametrizado: `CITIZEN` validando, `TECHNICIAN` rechazando, `ADMIN` en cualquier acción…
  - **Reabrir:** como `CITIZEN`, con `findForCurrentUser` (404 si no es suya). Como `OPERATOR`, sin esa comprobación.
  - **Historial:** primera página y página con token (criterio 6, en la unidad). El `CITIZEN` pasa por `findForCurrentUser`; `OPERATOR`, `TECHNICIAN` y `ADMIN`, no. Un token que no se puede leer da 400.
- **Ficheros (raíz de `lifecycle`, API pública):**
  - `IncidentStatusChanged.java`: `record(Long incidentId, IncidentStatus fromStatus, IncidentStatus toStatus, Long actorId, Instant occurredAt)`.
  - `StatusChangeResponse.java`: el record de la spec.
  - `TransitionForbiddenException.java` (decisión 2).
  - `ReasonRequiredException.java`: extiende `DomainException` (422, `VALIDATION_ERROR`). El manejador no traduce `ConstraintViolationException`, así que sin ella el servicio respondería 500.
  - `StatusChangeService.java`: una operación por acción más `history(incidentId, pageSize, pageToken)`. Todas son `@Transactional`; el historial, `readOnly`.
- **Verificar:** `./mvnw -Dtest='StatusChangeServiceTest,ModularityTests' test`
- [ ] Hecho

### 4. Controlador (primero el test)
- **Test:** `lifecycle/web/IncidentLifecycleControllerTest`, con `@WebMvcTest` y `@MockitoBean StatusChangeService`:
  - Las 7 acciones devuelven 200 con `IncidentResponse`.
  - `:reject`, `:request-info` y `:reopen` sin motivo o con un motivo en blanco → 422 `VALIDATION_ERROR`, sin llamar al servicio. Con 2001 caracteres, también 422; con 2000, 200.
  - El servicio lanza 401, 403, 404 o 409 → el código y el `code` correctos en ProblemDetail.
  - El historial con `pageSize` 0 o 101 → 422 `VALIDATION_ERROR`, sin llamar al servicio. Por defecto pasa 20 y `null`.
  - `PUT` y `DELETE` sobre `/status-changes` → 405 (criterio 6: el historial no se edita).
- **Ficheros:**
  - `lifecycle/web/StatusChangeRequest.java`: `record(@NotBlank @Size(max = 2000) String reason)`.
  - `lifecycle/web/IncidentLifecycleController.java`: los 8 endpoints de la spec. `:validate`, `:start`, `:resolve` y `:close` sin cuerpo; `:reject`, `:request-info` y `:reopen` con `StatusChangeRequest`.
- **Verificar:** `./mvnw -Dtest=IncidentLifecycleControllerTest test`
- [ ] Hecho

### 5. Integración de punta a punta
- **Test:** `lifecycle/StatusChangeIntegrationTest`, con `@SpringBootTest`, `@AutoConfigureMockMvc` y Testcontainers. `@MockitoBean CurrentUserService` con id y rol por test. Las incidencias se crean con `IncidentService` o `JdbcTemplate`.
  - Los 6 criterios de la spec, pasando por HTTP, el servicio y la base de datos.
  - El evento se publica en las transiciones reales y no en "solicitar información" (con `@RecordApplicationEvents`).
  - Si falla el guardado del `StatusChange`, el estado de la incidencia no cambia (decisión 8).
  - El `CITIZEN` no ve el historial de una incidencia ajena (404); el `ADMIN` lo ve y no puede hacer ninguna transición (403).
- **Verificar:** `./mvnw -Dtest=StatusChangeIntegrationTest test`
- [ ] Hecho

### 6. Deuda y CHANGELOG
- **`docs/specs/lifecycle/deuda-tecnica.md`** (lo crea #59, que ya tiene D-L1 y D-L2):
  - **D-L1, cerrada:** `actor_id` sin FK es el diseño (ADR-0003, spec en la versión de #60), y el actor sale del JWT (#65).
  - **D-L3:** `TransitionForbiddenException` (403 propio de `lifecycle`), que se resuelve con #42.
  - **D-L4:** `:resolve` sin datos de resolución, que remite a la D-19 de `incidents`.
- **`CHANGELOG.md`, en `[Unreleased]` → `Added`:** las 7 acciones y el historial de cambios de estado (RF09, RF12), con el evento `IncidentStatusChanged` y la migración `status_changes`.
- **Verificar:** `./mvnw -B verify`
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde (pega aquí el resumen de la salida).
- [ ] Prueba manual con el perfil `dev`:
  - Iniciar sesión como `operador@urbanpulse.dev` y como `ciudadano@urbanpulse.dev`.
  - Validar, rechazar sin motivo (422), validar como ciudadano (403) y ver el historial.
- [ ] Subagente `spec-verifier` con la ruta de la spec.
- [ ] Cada criterio de aceptación tiene su test:

| # | Criterio | Tests |
|---|---|---|
| 1 | Validar desde `REPORTED` | `StatusChangeServiceTest`, `IncidentLifecycleControllerTest`, `StatusChangeIntegrationTest` |
| 2 | Rechazar sin motivo → 422, sin `StatusChange` | `IncidentLifecycleControllerTest`, `StatusChangeServiceTest`, `StatusChangeIntegrationTest` |
| 3 | Rechazar desde `VALIDATED` con motivo | `StatusChangeServiceTest`, `StatusChangeIntegrationTest` |
| 4 | `RESOLVED → IN_PROGRESS` → 409 | `StatusChangeServiceTest`, `StatusChangeIntegrationTest` |
| 5 | Solicitar información sin cambiar el estado | `StatusChangeServiceTest`, `StatusChangeIntegrationTest` |
| 6 | Historial del más reciente al más antiguo y sin editar | `StatusChangeRepositoryIntegrationTest`, `IncidentLifecycleControllerTest` (405), `StatusChangeIntegrationTest` |

- [ ] `docs/api/openapi.json`: todavía no existe (#39), no aplica.
- [ ] `workspace.dsl`: ya tiene el componente `lifecycle`, y el modelo no dibuja entidades; no aplica.
- [ ] La spec pasa a `estado: implementada`.

## ¿Qué haría fallar esto?

- **Se repite la tabla de transiciones y se desincroniza con la de `incidents`:** `LifecycleAction` no tiene estado de origen, y el 409 lo prueba el criterio 4 contra el `changeStatus` real.
- **Cambia el estado pero no queda auditado, o al revés:** todo va en una transacción (test de integración con fallo forzado).
- **"Solicitar información" cambia el estado o publica el evento:** criterio 5 y `@RecordApplicationEvents`.
- **Un ciudadano valida o ve historiales ajenos:** tests de 403 y de 404.
- **`lifecycle` usa clases internas de `incidents` o de `identity`:** `ModularityTests`.
- **La migración no pasa `validate`:** `BackendApplicationTest` en el paso 1.
- **#65 y #66 no se han fusionado:** el paso 0 lo comprueba antes de empezar.

## Riesgos y notas

- **El 403 depende de #42** (decisión 2). Cuando llegue el mecanismo común, se sustituye `TransitionForbiddenException` en el servicio, sin tocar la entidad ni la migración.
- **`:resolve` sin datos de resolución:** queda para cuando haya roles, junto con P2 (D-19 de `incidents`).
- **Los listeners de #30 y #32 no pueden usar `currentUserId()`:** el evento ya lleva `actorId`.
- **Se puede repartir en varias PR** (por ejemplo, pasos 1-2, 3 y 4-6), todas con `Refs #27` salvo la última, con `Closes #27`.