# Plan · 010 · Técnicos limitados a sus departamentos

Spec: [spec.md](spec.md) · Issue: **#225** · PR: **#286** (la misma PR lleva la spec, este plan y el build, y la cierra con `Closes #225`)

## Contexto

RF11 y RF14, parte de `lifecycle` del pendiente V1-04. La spec 010 está aprobada con P-1 (la cola del técnico la limita `search` en otra spec), P-2 (ocultar "Empezar" en la pantalla), P-3 (solo se avisa al departamento nuevo) y P-4 (D-L4 la cierra la #301).

Este plan:

- comprueba el departamento del técnico en `StatusChangeService.start`;
- añade el evento público `IncidentAssigned`, que publica `AssignmentService.assign` al asignar y al reasignar;
- añade un listener en `NotificationListener` que avisa a los técnicos del departamento, una sola vez por técnico;
- adapta `scripts/demo-data` y el botón "Empezar" del frontend;
- actualiza la deuda (D-L5 cerrada, D-L4 abierta hasta la #301), el `CHANGELOG.md` y la instantánea OpenAPI.

**Sin migraciones, sin tablas, sin columnas y sin índices nuevos.** Los avisos usan `notifications` y su clave única `(event_key, recipient_id)`. Sin dependencias nuevas en `pom.xml` ni en `frontend/package.json`.

## Hechos comprobados en `develop` (2170239)

- **`identity.UserDirectory` (spec `identity/011`, PR #280, fusionada):**
  - `Set<Long> departmentIdsOf(Long userId)`: departamentos **activos** del técnico; vacío si no tiene, no es técnico o no existe.
  - `Set<Long> technicianIdsIn(Long departmentId)`: técnicos de un departamento **activo**; vacío si el departamento está de baja.
  - Si la consulta falla, lanzan la excepción (nunca vacío por error). No leen el usuario actual: sirven desde un listener.
  - `GET /api/v1/users/me` devuelve `departments` (`DepartmentSummary` con `id` y `name`); el frontend ya lo tiene en `User` de la sesión.
- **`StatusChangeService.start`:** hoy llama a `applyAsCurrentUser(START, …)` (rol y `changeStatus`) y después `acceptBy(technicianId)` sobre la asignación activa. **No** lee la incidencia con bloqueo antes. `resolve` sí: `requireAnyRole` → `findByIdForUpdate` → comprobación solo si el estado es el esperado → `applyTransition`. Es la plantilla para `start`.
- **`AssignmentService.assign`:** rol → `departmentExists` (422) → `moveToAssigned` (bloqueo, 404, 409) → `recordAssignment`. `replaceActiveAssignment` crea la `Assignment` con `startedAt = now` y `recordAssignment` guarda el `StatusChange` con el mismo `now`. Las dos fábricas truncan a micros, así que `startedAt` y `createdAt` coinciden.
  - **Ojo:** al reasignar **sí** se guarda un `StatusChange` `ASSIGNED -> ASSIGNED` (lo comprueba `AssignmentConcurrencyIntegrationTest`); lo que no se publica es `IncidentStatusChanged`. `occurredAt` es `startedAt` en los dos casos.
- **`NotificationListener`:** `@ApplicationModuleListener` (asíncrono, transacción propia, registro JDBC de ADR-0004). `insertAndQueueEmail` ya hace el `insertIfAbsent`, el `PENDING` según la preferencia y `NotificationCreated` solo si la fila es nueva. `EventKeys` deriva las claves de campos del evento. `event_key` es `varchar(120)`: `IncidentAssigned:<id>:<id>:<Instant>` cabe (< 90 caracteres).
- **ADR-0019 (aceptado, sustituye a 0014):** `search` podrá escuchar `IncidentAssigned` para la tabla de resumen del panel (DD-006) y aplicará cada evento solo si su `occurredAt` es posterior al guardado (`department_at`). El permiso del técnico en el panel no sale del evento sino de `UserDirectory.departmentIdsOf` e `incidentIdsAssignedTo`. No cambia nada de este plan, pero obliga a que `occurredAt` crezca con cada asignación de una misma incidencia.
- **Contrato:** `IncidentLifecycleController` documenta el 403 de `:start` como "Rol no permitido: FORBIDDEN". `LifecycleOpenApiErrorsIntegrationTest` comprueba los códigos de cada operación, que no cambian.
- **Tests que hoy llaman a `:start` con un técnico sin departamento** (darán 403 tras el paso 2): `StatusChangeServiceTest`, `StatusChangeIntegrationTest`, `AssignmentIntegrationTest`, `AssignmentConcurrencyIntegrationTest` y `incidents/VolumeDataIntegrationTest` (este último con `tecnico@urbanpulse.dev` real sobre incidencias al azar en `ASSIGNED`). En el build, `StatusChangeIntegrationTest` no ha hecho falta cambiarlo: sus `:start` dan 409 o 403 antes de llegar al departamento.
- **`scripts/demo-data`:** `buildPlan` recibe `technicians` (un número) y elige el técnico al azar con `random.int(0, technicians - 1)`. El seed del perfil `dev` (`afterMigrate.sql`) da al menos un técnico a cada departamento.
- **Frontend:** `StaffActionPanel` pinta las acciones de `availableActions(status, role)`; el técnico en `ASSIGNED` ve `start`. El departamento activo lo carga `IncidentDepartment` (de `incidents`, #275) con `GET /api/v1/incidents/{id}/assignments?pageSize=1`, sin exponerlo.

## Decisiones de este plan (a aprobar junto con él)

1. **`start` copia el orden de `resolve`.** `requireAnyRole(START)` → `findByIdForUpdate` (404) → si el estado es `ASSIGNED`, lee la asignación activa y comprueba `userDirectory.departmentIdsOf(currentUserId).contains(departmentId)`; si no, `ForbiddenException` → `applyTransition` (que da el 409 si no está en `ASSIGNED`) → `acceptBy`. Si no está en `ASSIGNED` no se consulta `identity`: el 409 llega antes que el 403 (criterio 6). La asignación activa se lee una sola vez y se reutiliza para `acceptBy`.
2. **Un fallo de `UserDirectory` no se captura.** La excepción sube y el manejador de `shared` responde 500 `INTERNAL_ERROR`; la transacción se revierte (criterio 7).
3. **`IncidentAssigned` en la raíz de `lifecycle`**, con el record y el javadoc de la spec. `replaceActiveAssignment` devuelve la `Assignment` guardada y `recordAssignment` publica `IncidentAssigned(incidentId, departmentId, assignment.getStartedAt())` después del `StatusChange`, de `IncidentStatusChanged` (si aplica) y de la auditoría, dentro de la misma transacción. Si algo falla antes, no se publica (criterio 11).
4. **Listener nuevo `on(IncidentAssigned)` en `NotificationListener`:** `findById` para el título → `technicianIdsIn(departmentId)` → un `Notification.create(técnico, …, EventKeys.of(event), event.occurredAt())` por técnico con `insertAndQueueEmail`. Sin filtro del actor (supuesto de la spec: si el operador es también técnico del departamento, recibe el aviso). Si `technicianIdsIn` falla, la excepción sale del listener, la transacción del listener se revierte entera y la publicación queda incompleta (criterio 17).
5. **El texto del aviso** es `"Nueva incidencia asignada a tu departamento: «<título>»"`, en `NotificationMessages.assignedToDepartment(title)`, con las comillas españolas de los demás avisos.
6. **Tests existentes que llaman a `:start`:** se les da el departamento al técnico, sin quitar ni relajar ninguna aserción. En los de `lifecycle` con `CurrentUserService` simulado, `@MockitoBean UserDirectory` con `departmentIdsOf` devolviendo el departamento de la asignación. En `VolumeDataIntegrationTest` (de `incidents`/`scripts/volume-data`) se cambia la muestra de `ASSIGNED` por incidencias asignadas a un departamento de `tecnico@urbanpulse.dev` (join con `assignments` activas y `user_departments`). **Toca un test de otro bloque:** se declara en la PR para que lo revise su dueño.
7. **Prueba de extremo a extremo con `identity` real** (`TechnicianDepartmentScopeIntegrationTest`): `UserDirectory` sin simular. Usuarios, departamentos y `user_departments` se insertan con `JdbcTemplate` en el `@BeforeEach`, como otros tests insertan `assignments`; `CurrentUserService` simulado como en el resto de `lifecycle`.
8. **Frontend:** `availableActions` no cambia. `StaffActionPanel`, solo si el rol es `TECHNICIAN` y el estado `ASSIGNED`, carga el departamento activo con una función nueva de `lifecycleApi` (`activeDepartmentId`, misma ruta que usa `IncidentDepartment`, sin tocar ese componente) y quita `start` mientras carga, si falla, si no hay asignación activa o si el departamento no está en `user.departments`.
9. **`scripts/demo-data`:** `generate.mjs` lee `departments` de `GET /api/v1/users/me` con el token de cada técnico. `buildPlan` recibe `technicianDepartments` (lista de listas de ids, por índice de técnico) en vez de `technicians`, y en `start` elige al azar entre los técnicos del departamento asignado. Antes de registrar ciudadanos, si una categoría activa tiene un departamento sin técnicos, el script termina con un error claro y código 1 (nunca manda un `:start` que vaya a dar 403).

## Pasos

Uno cada vez; cada paso deja el proyecto compilando y en verde. **Primero se escriben los tests del paso (rojo) y después el código (verde).** En Windows, `mvnw.cmd`.

### 0. Preparación

- Ficheros: ninguno.
- Test que lo demuestra: ninguno (línea base).
- Comprobar que la spec `identity/011` (#280) sigue en `develop` y que `UserDirectory` no ha cambiado de firma.
- Verificar: `./mvnw -B verify` y `cd frontend && npm ci && npm test`; anotar el número de tests.
- [x] Hecho

### 1. Texto y clave del aviso nuevo

- Ficheros:
  - `lifecycle/notification/NotificationMessages.java`: `assignedToDepartment(String title)`.
  - `lifecycle/IncidentAssigned.java`: el record de la spec (raíz de `lifecycle`, API pública), con su javadoc.
  - `lifecycle/notification/EventKeys.java`: `of(IncidentAssigned)` → `IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`.
- Test que lo demuestra (primero):
  - `NotificationMessagesTest.assignedToDepartment_includesTheTitle`.
  - `EventKeysTest`: la clave de `IncidentAssigned` sale solo de sus tres campos; dos eventos iguales dan la misma clave; con otro departamento u otro `occurredAt`, otra; con ids de 19 cifras cabe en 120 caracteres.
- Verificar: `./mvnw -Dtest='NotificationMessagesTest,EventKeysTest' test`
- [x] Hecho

### 2. `:start` solo en los departamentos del técnico (criterios 1–7)

- Ficheros:
  - `lifecycle/StatusChangeService.java`: `UserDirectory` en el constructor; `start` según la decisión 1; javadoc actualizado (ya no "cualquier TECHNICIAN").
  - Adaptar (decisión 6) `StatusChangeServiceTest` (constructor y stubs), `AssignmentIntegrationTest` y `AssignmentConcurrencyIntegrationTest`: `@MockitoBean UserDirectory` con el departamento del técnico. `StatusChangeIntegrationTest` no lo necesita (ver "Hechos comprobados").
  - En el build, la muestra de `incidents/VolumeDataIntegrationTest` (paso 6) se adelanta a este paso, para que el proyecto no quede en rojo entre los pasos 2 y 6.
- Test que lo demuestra (primero), en `StatusChangeServiceTest` con `UserDirectory` simulado:
  - `start_technicianOfTheAssignedDepartment_startsAndAcceptsIt` (criterio 1).
  - `start_technicianOfAnotherDepartment_throwsForbiddenAndChangesNothing` (criterio 2): `never()` sobre `changeStatus`, `save`, `publishEvent` y `acceptBy`.
  - `start_technicianOfTwoDepartments_startsTheOneOfTheSecond` (criterio 3).
  - `start_technicianWithoutDepartments_throwsForbidden` (criterio 4).
  - `start_departmentOutOfService_throwsForbidden` (criterio 5, a nivel unitario: `departmentIdsOf` no lo devuelve).
  - Orden de errores (criterio 6): sin rol → 403 sin llamar a `findByIdForUpdate`; incidencia inexistente → 404 sin consultar `UserDirectory`; estado distinto de `ASSIGNED` → 409 sin consultar `UserDirectory`.
  - `start_whenDirectoryFails_propagatesAndChangesNothing` (criterio 7).
  - `start_readsTheIncidentWithLockBeforeCheckingTheDepartment` (criterio 8, orden con `InOrder`).
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,StatusChangeIntegrationTest,AssignmentIntegrationTest,AssignmentConcurrencyIntegrationTest' test`
- [x] Hecho

### 3. 403 en la API y descripción del contrato

- Ficheros:
  - `lifecycle/web/IncidentLifecycleController.java`: descripción del 403 de `:start`: "Rol no permitido, o la incidencia no es de uno de sus departamentos: FORBIDDEN".
  - `docs/api/openapi.json`: regenerado.
- Test que lo demuestra (primero):
  - `IncidentLifecycleControllerTest.start_outsideTheTechnicianDepartments_returns403ProblemDetail`: servicio simulado lanzando `ForbiddenException`; 403, `application/problem+json`, `code` `FORBIDDEN` y `requestId`.
  - `IncidentLifecycleControllerTest.start_whenDirectoryFails_returns500WithoutDetails` (criterio 7 en la API).
  - `OpenApiContractTest` en rojo hasta regenerar; `LifecycleOpenApiErrorsIntegrationTest` sigue en verde (mismos códigos).
- Verificar: `./mvnw -Dtest=IncidentLifecycleControllerTest test`, después `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y `./mvnw -Dtest='OpenApiContractTest,LifecycleOpenApiErrorsIntegrationTest' test`
- [x] Hecho

### 4. Publicar `IncidentAssigned` al asignar y reasignar (criterios 9–11)

- Ficheros: `lifecycle/AssignmentService.java` (decisión 3).
- Test que lo demuestra (primero):
  - `AssignmentServiceTest`:
    - `assign_fromValidated_publishesIncidentAssignedWithTheStartOfTheAssignment` (criterio 9): `occurredAt` igual a `startedAt` de la asignación guardada y al `createdAt` del `StatusChange`; siguen `IncidentStatusChanged` y la auditoría.
    - `assign_fromReopened_publishesIncidentAssigned` (criterio 9).
    - `reassign_publishesIncidentAssignedWithTheNewDepartmentAndNoStatusChangedEvent` (criterio 10).
    - `reassign_publishesALaterOccurredAtThanThePreviousAssignment` (ADR-0019: `search` descarta un evento con `occurredAt` anterior al guardado).
    - Criterio 11, un test por fallo: 403, 422 `INVALID_DEPARTMENT`, 404, 409 y choque del índice (`AssignmentConflictException`): ningún `IncidentAssigned` publicado.
  - `AssignmentIntegrationTest` (con `@RecordApplicationEvents`, como ya hace): asignar y reasignar publican un `IncidentAssigned` cada uno con el departamento correcto; un `:assign` con 409 no publica ninguno.
- Verificar: `./mvnw -Dtest='AssignmentServiceTest,AssignmentIntegrationTest' test`
- [x] Hecho

### 5. Aviso a los técnicos del departamento (criterios 12–17)

- Ficheros: `lifecycle/notification/NotificationListener.java`: `UserDirectory` en el constructor y `on(IncidentAssigned)` (decisión 4).
- Test que lo demuestra (primero):
  - `NotificationListenerTest` (unitario, `UserDirectory` simulado):
    - `onIncidentAssigned_notifiesEachTechnicianOfTheDepartmentAndNobodyElse` (criterio 12: tres técnicos, tres `insertIfAbsent` con el título y la clave del evento).
    - `onIncidentAssigned_technicianWithEmail_queuesTheEmail` y `…_withoutEmail_onlyInApp` (criterio 14).
    - `onIncidentAssigned_departmentWithoutTechnicians_createsNothing` (criterio 15; el departamento de baja llega como conjunto vacío de `identity`).
    - `onIncidentAssigned_whenDirectoryFails_throwsAndCreatesNothing` (criterio 17).
    - Reasignación A → B: solo se consulta B (criterio 16).
  - `NotificationListenerIntegrationTest` (Testcontainers, `UserDirectory` simulado):
    - `onIncidentAssigned_sameEventTwice_storesOneNoticePerTechnicianAndQueuesEmailOnce` (criterio 13 y 14: `notifications` y `NotificationCreated` una vez).
    - `onIncidentAssigned_afterAFailedAttempt_retryDoesNotDuplicate` (criterio 17: un técnico ya tenía el aviso; al reenviar no recibe otro).
    - `publish_inRolledBackTransaction_notifiesNoTechnician` (criterio 11 visto desde el listener).
- Verificar: `./mvnw -Dtest='NotificationListenerTest,NotificationListenerIntegrationTest,EmailNotificationIntegrationTest' test`
- [x] Hecho

### 6. Flujo completo con `identity` real (criterios 5, 8 y 23) y `VolumeDataIntegrationTest`

- Ficheros:
  - `src/test/java/.../lifecycle/TechnicianDepartmentScopeIntegrationTest.java` (nuevo, decisión 7).
  - `AssignmentConcurrencyIntegrationTest`: caso nuevo de dos técnicos del mismo departamento.
  - `incidents/VolumeDataIntegrationTest`: muestra de `ASSIGNED` limitada a los departamentos de `tecnico@urbanpulse.dev` (decisión 6, se declara en la PR).
- Test que lo demuestra (primero):
  - `TechnicianDepartmentScopeIntegrationTest`:
    - `assign_notifiesTheTechniciansOfTheDepartment_thenOnlyOneOfThemCanStart`: asignar a A → avisos a los técnicos de A (espera asíncrona con Awaitility, como los demás tests de listeners) → técnico de B recibe 403 y nada cambia (estado, asignación, `status_changes`, auditoría) → técnico de A recibe 200 y queda en la asignación.
    - `reassign_notifiesOnlyTheNewDepartment` (criterios 10 y 16).
    - `start_departmentOutOfService_returns403UntilReassigned` (criterio 5): baja lógica de A con SQL, 403; reasignar a C activo y un técnico de C empieza con 200.
  - `AssignmentConcurrencyIntegrationTest.start_twoTechniciansOfTheSameDepartment_oneGets200AndTheOther409` (criterio 8).
  - `VolumeDataIntegrationTest.smoke_validTransitionsOnSampleIncidents_succeed` sigue en verde.
- Verificar: `./mvnw -Dtest='TechnicianDepartmentScopeIntegrationTest,AssignmentConcurrencyIntegrationTest,VolumeDataIntegrationTest,ModularityTests' test`
- [x] Hecho

### 7. Datos de demo (criterio 18)

- Ficheros: `scripts/demo-data/lib/plan.mjs`, `scripts/demo-data/generate.mjs`, `scripts/demo-data/README.md` (decisión 9); sus tests.
- Test que lo demuestra (primero):
  - `plan.test.mjs`: con `technicianDepartments`, el actor de cada `start` es un técnico del `departmentId` del `assign` anterior; sigue resolviendo quien empezó; la misma semilla da el mismo plan; un departamento sin técnicos lanza un error claro.
  - `generate.test.mjs`: con la API simulada, lee `/api/v1/users/me` de cada técnico, y si un departamento de una categoría activa no tiene técnicos termina con código 1 sin registrar ciudadanos.
- Verificar: `node --test 'scripts/demo-data/**/*.test.mjs'` y, con el backend en `dev`, `node scripts/demo-data/generate.mjs` sin ningún 403 en el resumen.
- [x] Hecho

### 8. Botón "Empezar" en la pantalla (criterios 19–22)

- Ficheros: `frontend/src/features/lifecycle/lifecycleApi.ts` (`activeDepartmentId`), `frontend/src/features/lifecycle/StaffActionPanel.tsx` (decisión 8).
- Test que lo demuestra (primero), Vitest + Testing Library + MSW:
  - `lifecycleApi.test.ts`: `activeDepartmentId` devuelve el departamento si la asignación más reciente no tiene `endedAt`, y `null` si no hay o está cerrada.
  - `StaffActionPanel.test.tsx`:
    - técnico de otro departamento: sin "Empezar" (criterio 19);
    - técnico del departamento: con "Empezar" (criterio 20);
    - técnico sin departamentos: sin "Empezar" (criterio 21);
    - la carga del departamento falla (500 de MSW): sin "Empezar" y el resto del panel se pinta (criterio 22);
    - sin usuario en la sesión (falla `/users/me`): el panel no pinta nada y no rompe (criterio 22);
    - el operador en `ASSIGNED` ve sus acciones sin pedir la asignación.
- Verificar: `cd frontend && npm ci && npm run lint && npm run build && npm test`
- [x] Hecho

### 9. Deuda técnica y CHANGELOG

- Ficheros:
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L5 → **Cerrada** (se resuelve con la #225, spec 010; la cola por departamento queda en `search`, P-1). D-L4 → sigue **Abierta**, "Se resuelve con" la #301 (asignar a un técnico concreto o a un equipo del departamento), con el texto de la spec.
  - `CHANGELOG.md`, `[Unreleased]`: en **Added**, el evento `IncidentAssigned` y los avisos a los técnicos del departamento (spec `lifecycle/010`, #225); en **Changed**, `:start` responde 403 fuera de los departamentos del técnico, el script de demo elige técnicos del departamento y la pantalla oculta "Empezar".
- Test que lo demuestra: ninguno (documentación); se revisa en la PR.
- Verificar: `git diff develop -- docs/specs/lifecycle/deuda-tecnica.md CHANGELOG.md`
- [x] Hecho

### 10. Verificación final y revisión

- Ficheros: `spec.md` (`estado: implementada`) y este plan (casillas).
- Test que lo demuestra: la suite completa.
- Verificar: `./mvnw -B verify`; `cd frontend && npm run lint && npm run build && npm test`; `node --test 'scripts/demo-data/**/*.test.mjs'`. Después, el subagente `spec-verifier` con la ruta de la spec y `/code-review` sobre el diff.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1730, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (línea base: 1635)
- [x] Frontend: `npm run lint` (sin avisos en lo tocado), `npm run build` y `npm test` en verde: 56 ficheros, 599 tests (línea base: 52 y 537)
- [x] `node --test 'scripts/demo-data/**/*.test.mjs'` en verde: 43 tests. Ejecución real con el perfil `dev` (base desechable): 300 incidencias, sin errores ni 403
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `StatusChangeServiceTest.start_technicianOfTheAssignedDepartment_startsAndAcceptsIt`, `TechnicianDepartmentScopeIntegrationTest.assign_notifiesTheTechniciansOfTheDepartment_thenOnlyOneOfThemCanStart`
  - Criterio 2 → `StatusChangeServiceTest.start_technicianOfAnotherDepartment_throwsForbiddenAndChangesNothing`, `IncidentLifecycleControllerTest.start_outsideTheTechnicianDepartments_returns403ProblemDetail`, `TechnicianDepartmentScopeIntegrationTest`
  - Criterio 3 → `StatusChangeServiceTest.start_technicianOfTwoDepartments_startsTheOneOfTheSecond`
  - Criterio 4 → `StatusChangeServiceTest.start_technicianWithoutDepartments_throwsForbidden`
  - Criterio 5 → `StatusChangeServiceTest.start_departmentOutOfService_throwsForbidden`, `TechnicianDepartmentScopeIntegrationTest.start_departmentOutOfService_returns403UntilReassigned`
  - Criterio 6 → tests de orden de errores en `StatusChangeServiceTest`
  - Criterio 7 → `StatusChangeServiceTest.start_whenDirectoryFails_propagatesAndChangesNothing`, `IncidentLifecycleControllerTest.start_whenDirectoryFails_returns500WithoutDetails`
  - Criterio 8 → `StatusChangeServiceTest.start_readsTheIncidentWithLockBeforeCheckingTheDepartment`, `AssignmentConcurrencyIntegrationTest.start_twoTechniciansOfTheSameDepartment_oneGets200AndTheOther409`
  - Criterio 9 → `AssignmentServiceTest.assign_fromValidated_…`, `…_fromReopened_…`, `AssignmentIntegrationTest`
  - Criterio 10 → `AssignmentServiceTest.reassign_publishesIncidentAssignedWithTheNewDepartmentAndNoStatusChangedEvent`
  - Criterio 11 → tests de fallos de `AssignmentServiceTest`, `AssignmentIntegrationTest`, `NotificationListenerIntegrationTest.publish_inRolledBackTransaction_notifiesNoTechnician`
  - Criterio 12 → `NotificationListenerTest.onIncidentAssigned_notifiesEachTechnicianOfTheDepartmentAndNobodyElse`, `TechnicianDepartmentScopeIntegrationTest`
  - Criterio 13 → `NotificationListenerIntegrationTest.onIncidentAssigned_sameEventTwice_…`, `EventKeysTest`
  - Criterio 14 → `NotificationListenerTest` (con y sin correo), `NotificationListenerIntegrationTest`
  - Criterio 15 → `NotificationListenerTest.onIncidentAssigned_departmentWithoutTechnicians_createsNothing`
  - Criterio 16 → `NotificationListenerTest` (reasignación), `TechnicianDepartmentScopeIntegrationTest.reassign_notifiesOnlyTheNewDepartment`
  - Criterio 17 → `NotificationListenerTest.onIncidentAssigned_whenDirectoryFails_…`, `NotificationListenerIntegrationTest.onIncidentAssigned_afterAFailedAttempt_retryDoesNotDuplicate`
  - Criterio 18 → `plan.test.mjs`, `generate.test.mjs`
  - Criterios 19–22 → `StaffActionPanel.test.tsx`, `lifecycleApi.test.ts`
  - Criterio 23 → todo lo anterior, `ModularityTests`, `OpenApiContractTest` y `./mvnw -B verify`
- [x] `docs/api/openapi.json` regenerado (solo cambia la descripción del 403 de `:start`)
- [x] `workspace.dsl` y ADR: no cambian (sin módulos, dependencias ni tecnologías nuevas; P3 → P1 ya permitido)
- [x] `deuda-tecnica.md` (D-L5 cerrada, D-L4 abierta hasta la #301 y D-L21 nueva por `scripts/volume-data`) y `CHANGELOG.md` actualizados

## ¿Qué haría fallar esto?

- `start` comprueba el departamento antes de leer con bloqueo o antes del estado → una incidencia inexistente o en otro estado da 403 en vez de 404/409 → se detecta con los tests de orden del paso 2.
- Un fallo de `UserDirectory` se trata como "sin departamentos" (403) o se captura → se detecta con `start_whenDirectoryFails_…` (500) y `onIncidentAssigned_whenDirectoryFails_…`.
- `IncidentAssigned` se publica antes del choque del índice o fuera de la transacción → se publicaría en un `:assign` fallido → se detecta con los tests del criterio 11.
- La clave de idempotencia incluye algo que no viene del evento (p. ej. `Instant.now()` en el listener) → un reenvío duplica avisos → se detecta con `onIncidentAssigned_sameEventTwice_…`.
- Los tests existentes con técnicos sin departamento se "arreglan" quitando aserciones → prohibido; se revisa en el diff que solo se añade el departamento del técnico.
- El script de demo elige un técnico de otro departamento → 403 en `:start` → se detecta con `plan.test.mjs` y con la ejecución real.
- El panel muestra "Empezar" mientras carga o tras un error → se detecta con los tests de los criterios 19–22.

## Riesgos y notas

- **Sin índices nuevos.** `technicianIdsIn` y `departmentIdsOf` son consultas de `identity` ya indexadas por su dueño; `lifecycle` no añade consultas por departamento propias. Si el volumen lo pidiera, lo decidiría `identity`.
- **Tests de otros bloques:** `VolumeDataIntegrationTest` cambia su muestra (decisión 6). Se avisa en la PR a quien lleva `scripts/volume-data`.
- **Avisos a técnicos que entran después:** se avisa a los técnicos que tiene el departamento al procesar el evento (supuesto de la spec). Aceptado: es un aviso, no un permiso.
- **Carga de avisos:** un departamento con muchos técnicos genera un aviso (y quizá un correo) por técnico y asignación. No está medido: si la medición de carga (#237) lo pidiera, se decidiría con datos.
- **Consumidores de `IncidentAssigned`** (`search`, DD-006, ADR-0019): idempotentes y ordenados por `occurredAt` (ADR-0004 y ADR-0019); el evento no lleva actor ni departamento anterior. Si dos asignaciones de la misma incidencia tuvieran el mismo `occurredAt` (reloj con poca resolución), `search` se quedaría con la primera: el bloqueo de fila de `:assign` las serializa y `Instant.now()` va en micros, y el test de la reasignación lo comprueba.
- **P-1 (cola del técnico)** no se toca aquí: hasta la spec de `search`, la bandeja sigue enseñando al técnico todas las `ASSIGNED`, aunque solo pueda empezar las suyas.
