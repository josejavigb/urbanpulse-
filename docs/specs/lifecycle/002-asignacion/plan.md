# Plan · 002 · Asignación de una incidencia a un departamento

Spec: [spec.md](spec.md) · Issue: **#30** (una sola PR con plan, código, tests y documentación, `Closes #30`)

> **Nota (2026-12-27):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) quita los dos estados del texto de la auditoría. Van solo en `fromStatus` y `toStatus`.

## Contexto

RF11: el operador asigna una incidencia validada a un departamento y la reasigna si hace falta, dejando constancia de quién, cuándo y por qué. El técnico que acepta el trabajo queda guardado y solo él puede resolverla. La spec 002 está en `develop` (#100) y pasa a `aprobada` con este plan.

Este plan añade al módulo `lifecycle`:
- La entidad `Assignment` y la tabla `assignments`, con una sola asignación activa por incidencia.
- `AssignmentService`: `:assign`, el historial de asignaciones y `incidentIdsAssignedTo` para `search`.
- Los cambios de `:start` (guarda al técnico) y `:resolve` (solo ese técnico).
- La auditoría (RF18, spec `identity/008`) de `:assign` y de todos los cambios de estado de la spec 001.
- La lectura con bloqueo en `requestInfo` (cierra D-L9).

No se toca el código de otros módulos. No hay dependencias nuevas en `pom.xml`.

## Hechos comprobados en `develop` (`2c8b950`)

- **`incidents`:**
  - `IncidentService.findByIdForUpdate(Long)` (#114, spec `incidents/007`): `IncidentResponse` con bloqueo de fila; exige transacción (`MANDATORY`); 404 `INCIDENT_NOT_FOUND` y 409 `INCIDENT_LOCKED` si la espera (3 s) vence. Debe ser la primera lectura de la incidencia en la transacción; un `changeStatus` posterior ya tiene el bloqueo.
  - `IncidentService.changeStatus(id, target)` → `IncidentStatusTransition(fromStatus, incident)`; 404 y 409 `INVALID_STATUS_TRANSITION`. `canTransitionTo` permite `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED`, y no `ASSIGNED → ASSIGNED`.
- **`identity`:** `CatalogService.departmentExists(Long)` (activo y existente) e `InvalidDepartmentException()` (422 `INVALID_DEPARTMENT`), las dos en el paquete raíz. `requireAnyRole`, `currentUserId()` y `ForbiddenException` como en la spec 001.
- **`shared`:** `AuditableAction.of(actorId, action, resourceType, resourceId, detail, occurredAt)`, con códigos en `MAYUSCULAS_SNAKE` de 64 caracteres como mucho y `detail` de 2000 como mucho. Se publica dentro de la transacción y solo si algo cambia, como en `identity.catalog.CatalogAdminService`.
- **`lifecycle`:** `StatusChangeService`, `LifecycleAction` (7 acciones) y `StatusChangeRepository` de la spec 001; `IncidentStatusChanged` y sus listeners de la spec 003.
- **Eventos:** el registro JDBC de publicaciones (#82) está en `develop`: las publicaciones incompletas se reenvían al arrancar.
- **Migraciones:** la última es `V202610291000__lifecycle_create_notifications.sql`.

## Decisiones de este plan (a aprobar junto con él)

1. **`:assign` lee siempre con `findByIdForUpdate`.** Es la primera lectura de la incidencia y decide el camino: en `ASSIGNED`, reasignación sin `changeStatus` (decisión 9 de la spec); en otro estado, `changeStatus(ASSIGNED)`, que ya tiene el bloqueo. Serializa `:assign` con otro `:assign` y con `:start` (decisión 13).
2. **Orden de `:assign`** (decisión 8 de la spec): `@Valid` (422) → `requireAnyRole(OPERATOR)` (401/403) → `departmentExists` (422 `INVALID_DEPARTMENT`) → `findByIdForUpdate` (404) → estado (409).
3. **Cerrar y crear con `flush` en medio.** Se cierra la activa (`ended_at = now`), `flush()`, y se guarda la nueva con `saveAndFlush`. Sin el `flush`, Hibernate haría el `INSERT` antes que el `UPDATE` y chocaría con el índice único.
4. **Choque con el índice único → 409 `ASSIGNMENT_CONFLICT`** (`AssignmentConflictException`), solo si la constraint es `assignments_incident_active_idx`. Otra violación sigue siendo 500.
5. **`:start` guarda al técnico** en la asignación activa, después de `changeStatus(IN_PROGRESS)`. Sin asignación activa, `IllegalStateException` (500) y nada se confirma: toda incidencia en `ASSIGNED` tiene una (supuesto 3 de la spec).
6. **`:resolve` solo para el técnico de la asignación activa:** rol → `findByIdForUpdate` (404) → si está en `IN_PROGRESS` y el técnico no es el usuario actual, 403 `FORBIDDEN` → `changeStatus` (409 fuera de `IN_PROGRESS`).
7. **Eventos:** `IncidentStatusChanged` solo cuando el estado cambia (`VALIDATED`/`REOPENED → ASSIGNED`); la reasignación no publica ningún evento de dominio.
8. **Auditoría (RF18):** cada acción publica `AuditableAction` con recurso `INCIDENT`, tras guardar el `StatusChange` y en la misma transacción; nada si la acción falla. El código va en `LifecycleAction.auditAction()`; el detalle lo arma `LifecycleAudit`, recortado a 2000 caracteres.

   | Acción | Código | Detalle |
   |---|---|---|
   | `:validate` | `INCIDENT_VALIDATED` | `REPORTED → VALIDATED. Motivo: <motivo>` |
   | `:reject` | `INCIDENT_REJECTED` | `<origen> → REJECTED. Motivo: <motivo>` |
   | `:request-info` | `INCIDENT_INFO_REQUESTED` | `REPORTED → REPORTED. Motivo: <motivo>` |
   | `:assign` | `INCIDENT_ASSIGNED` | `<origen> → ASSIGNED. Departamento: <id>. Motivo: <motivo>` (también al reasignar) |
   | `:start` | `INCIDENT_STARTED` | `ASSIGNED → IN_PROGRESS` |
   | `:resolve` | `INCIDENT_RESOLVED` | `IN_PROGRESS → RESOLVED. Motivo: <nota>` |
   | `:close` | `INCIDENT_CLOSED` | `RESOLVED → CLOSED` |
   | `:reopen` | `INCIDENT_REOPENED` | `<origen> → REOPENED. Motivo: <motivo>` |

9. **`requestInfo` lee con `findByIdForUpdate`** en lugar de `findById` (cierra D-L9).
10. **Controlador nuevo, `AssignmentController`**, con la misma ruta base que `IncidentLifecycleController`, que no cambia.
11. **`incidentIdsAssignedTo`** sin rol (no tiene endpoint), ids ascendentes, sin paginar (D-L8). `AGENTS.md` permite P4 → P3 solo para este método, en esta misma PR.
12. **Historial de asignaciones:** `requireAnyRole(OPERATOR, TECHNICIAN, ADMIN)` → token (400 `INVALID_PAGE_TOKEN`) → `findById` (404) → keyset `(started_at, id)` descendente, como `StatusChangeRepository`.

## Pasos

Uno cada vez, y cada paso deja el proyecto compilando y en verde, salvo `OpenApiContractTest` entre los pasos 6 y 8. En Windows, `mvnw.cmd`.

### 0. Preparación
- Ficheros: ninguno.
- Test que lo demuestra: ninguno (preparación).
- Rama `feature/lifecycle-assignment` desde `develop` actualizado (con la #114).
- Este plan y la spec en `estado: aprobada`, con las decisiones 9, 12 y 13 de la spec y el contrato al día (`findByIdForUpdate`, `ASSIGNMENT_CONFLICT`, `INCIDENT_LOCKED`, auditoría).
- Verificar: `./mvnw -B verify` como línea base: anotar el número de tests.
- [x] Hecho

### 1. Migración, entidad y repositorio (primero el test)
- Ficheros:
  - `db/migration/V202610301000__lifecycle_create_assignments.sql` (CRLF, ASCII, cabecera sobre las FK).
  - `lifecycle/domain/Assignment.java` y `lifecycle/domain/AssignmentRepository.java`.
- Test que lo demuestra:
  - **`lifecycle/domain/AssignmentTest`:** la fábrica guarda los campos, empieza sin técnico y sin `endedAt`, trunca a micros, no tiene setters públicos; `end(instant)` y `acceptBy(technicianId)`.
  - **En `DatabaseMigrationTest`:** `assignments` sin FK; índice único parcial `assignments_incident_active_idx` (`where ended_at is null`); índices `assignments_incident_started_idx` y `assignments_department_active_idx`; la `CHECK` de `ended_at >= started_at`.
  - **`lifecycle/domain/AssignmentRepositoryIntegrationTest`** (Testcontainers):
    - guarda y recupera la activa (`findByIncidentIdAndEndedAtIsNull`);
    - una segunda activa para la misma incidencia la rechaza el índice; cerrada la primera y con `flush`, se admite;
    - historial del más reciente al más antiguo, con cursor, desempate por `id` y `Limit`;
    - `findActiveIncidentIdsByDepartmentId` solo devuelve las activas de ese departamento.
- Verificar: `./mvnw -Dtest='AssignmentTest,AssignmentRepositoryIntegrationTest,DatabaseMigrationTest,BackendApplicationTest' test`
- [x] Hecho

### 2. `ASSIGN` y códigos de auditoría en `LifecycleAction` (primero el test)
- Ficheros: `lifecycle/LifecycleAction.java` (valor `ASSIGN` y campo `auditAction`), `lifecycle/LifecycleAudit.java` (package-private).
- Test que lo demuestra:
  - `LifecycleActionTest`: 8 acciones; fila `ASSIGN` (`ASSIGNED`, `OPERATOR`, motivo obligatorio); `ADMIN` sigue sin ninguna; cada acción tiene el código de la decisión 8, todos distintos.
  - `lifecycle/LifecycleAuditTest`: el detalle de cada forma (con y sin motivo, con departamento), recurso `INCIDENT`, y un motivo de 2000 caracteres se recorta a 2000 sin lanzar.
- Verificar: `./mvnw -Dtest='LifecycleActionTest,LifecycleAuditTest' test`
- [x] Hecho

### 3. Auditoría de los cambios de estado y bloqueo en `requestInfo` (primero el test)
- Ficheros: `lifecycle/StatusChangeService.java`.
- Test que lo demuestra: `StatusChangeServiceTest`:
  - cada acción publica su `AuditableAction` (código, actor, incidencia, detalle) después de guardar el `StatusChange`;
  - 401, 403, 404 y 409: ningún `AuditableAction`;
  - `requestInfo` lee con `findByIdForUpdate` y nunca con `findById`; publica exactamente `InformationRequested` y `AuditableAction`, y ningún `IncidentStatusChanged`;
  - los parametrizados por acción excluyen `ASSIGN` (es de `AssignmentService`); `publishedEvent()` filtra por tipo.
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,StatusChangeIntegrationTest,NotificationIntegrationTest' test`
- [x] Hecho

### 4. `AssignmentService`: asignar, reasignar, historial y método para `search` (primero el test)
- Ficheros (raíz de `lifecycle`): `AssignmentService.java`, `AssignmentResponse.java`, `AssignmentConflictException.java`.
- Test que lo demuestra: `lifecycle/AssignmentServiceTest`, con Mockito (`IncidentService`, `CatalogService`, `CurrentUserService`, `AssignmentRepository`, `StatusChangeRepository`, `ApplicationEventPublisher`):
  - criterio 1: desde `VALIDATED`, `changeStatus(ASSIGNED)`, asignación nueva sin técnico con `assignedBy`, `StatusChange` con el motivo, `IncidentStatusChanged` y `INCIDENT_ASSIGNED`;
  - criterio 2: desde `REOPENED`, cierra la anterior y crea otra;
  - criterio 3: en `ASSIGNED`, sin `changeStatus`, `StatusChange` `ASSIGNED → ASSIGNED`, sin `IncidentStatusChanged` y con `INCIDENT_ASSIGNED`; también al mismo departamento (decisión 7 de la spec);
  - orden (decisión 2), con `InOrder`: rol → departamento → `findByIdForUpdate` → `changeStatus`;
  - `InOrder`: `end` y `flush()` antes de `saveAndFlush` de la nueva;
  - criterios 5, 7, 8 y 9: 422 `INVALID_DEPARTMENT`, 409, 404, 401 y 403 sin guardar ni publicar nada;
  - choque con el índice → `ASSIGNMENT_CONFLICT`; otra `DataIntegrityViolationException` se propaga tal cual;
  - historial: roles `OPERATOR`, `TECHNICIAN`, `ADMIN`; 403 del `CITIZEN` sin leer nada; token ilegible → 400; 404;
  - `incidentIdsAssignedTo`: delega en el repositorio; con `null`, lista vacía.
- Verificar: `./mvnw -Dtest='AssignmentServiceTest,ModularityTests' test`
- [x] Hecho

### 5. Técnico responsable en `:start` y `:resolve` (primero el test)
- Ficheros: `lifecycle/StatusChangeService.java`.
- Test que lo demuestra: `StatusChangeServiceTest`:
  - criterio 10: `:start` guarda al usuario actual como técnico de la asignación activa; sin asignación activa, `IllegalStateException`;
  - criterio 11: `:resolve` de otro técnico → 403 sin `changeStatus`, sin guardar ni publicar; del técnico que aceptó → `RESOLVED`; fuera de `IN_PROGRESS`, el 409 de `changeStatus`; 404 de `findByIdForUpdate`.
  - Test adaptado: `StatusChangeIntegrationTest.resolve_withoutNote_returns422AndWithNoteRecordsIt` crea en la fixture la asignación aceptada por el técnico del test (las aserciones no cambian).
- Verificar: `./mvnw -Dtest='StatusChangeServiceTest,StatusChangeIntegrationTest' test`
- [x] Hecho

### 6. Controlador (primero el test)
- Ficheros: `lifecycle/web/AssignRequest.java`, `lifecycle/web/AssignmentController.java`.
- Test que lo demuestra: `lifecycle/web/AssignmentControllerTest`, con `@WebMvcTest` y `@MockitoBean AssignmentService`:
  - `:assign`: 200 con `IncidentResponse`; sin `departmentId`, sin motivo, motivo en blanco o de 2001 → 422 `VALIDATION_ERROR` sin llamar al servicio; con 2000, 200; 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`, 409 `ASSIGNMENT_CONFLICT` y 422 `INVALID_DEPARTMENT` en ProblemDetail.
  - Historial: 200 con `CursorPage`; por defecto 20 y `null`; `pageSize` 0 o 101 → 422; 400 `INVALID_PAGE_TOKEN`; 401, 403 y 404.
- Verificar: `./mvnw -Dtest=AssignmentControllerTest test`
- [x] Hecho

### 7. Integración de punta a punta y concurrencia
- Ficheros: solo los tests de este paso.
- Test que lo demuestra:
  - `lifecycle/AssignmentIntegrationTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers, `@RecordApplicationEvents`, helper `asUser(id, Role)` de `StatusChangeIntegrationTest`; departamentos reales de la migración de `identity` y uno dado de baja con `JdbcTemplate`):
    - criterios 1 a 17 por HTTP, servicio y base de datos;
    - criterio 14: con `CHECK (false) NOT VALID` temporal en `status_changes` y, aparte, en `assignments` (quitadas en un `finally`): 500, la incidencia no cambia y la asignación anterior sigue activa;
    - choque con el índice: un `@MockitoSpyBean AssignmentRepository` inserta otra activa en una transacción aparte justo antes de `saveAndFlush` → 409 `ASSIGNMENT_CONFLICT`, la incidencia no cambia y no hay `StatusChange`;
    - `:resolve` de un técnico distinto del que aceptó → 403 `FORBIDDEN` y sigue en `IN_PROGRESS`;
    - `AuditableAction` `INCIDENT_ASSIGNED` y los de los cambios de estado, recogidos con `ApplicationEvents`.
  - `lifecycle/AssignmentConcurrencyIntegrationTest` (sin `@Transactional`, dos hilos y `CountDownLatch`, como `incidents/IncidentLockIntegrationTest`):
    - dos `:assign` simultáneos sobre una `VALIDATED`: los dos terminan bien y en serie (uno asigna y otro reasigna), hay exactamente una activa y dos `StatusChange`;
    - una reasignación y un `:start` simultáneos: si acaba en `IN_PROGRESS`, la asignación activa tiene técnico; si la reasignación llega tarde, 409 `INVALID_STATUS_TRANSITION`.
- Verificar: `./mvnw -Dtest='AssignmentIntegrationTest,AssignmentConcurrencyIntegrationTest' test`
- [x] Hecho

### 8. Instantánea OpenAPI
- Ficheros: `docs/api/openapi.json`.
- Test que lo demuestra: `OpenApiContractTest`.
- `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. Solo deben aparecer `POST /api/v1/incidents/{id}:assign`, `GET /api/v1/incidents/{id}/assignments` y los esquemas `AssignRequest`, `AssignmentResponse` y `CursorPageAssignmentResponse`.
- Verificar: `./mvnw -Dtest=OpenApiContractTest test`
- [x] Hecho

### 9. Documentación de cierre
- Ficheros:
  - `AGENTS.md`: P4 → P3 solo para `AssignmentService.incidentIdsAssignedTo`.
  - `docs/specs/lifecycle/003-notificaciones/spec.md` y `plan.md`: criterio 5 con el reenvío de la #82 y la prueba manual hecha.
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L8 nueva; D-L9 y D-L10 cerradas.
  - `CHANGELOG.md`: la entrada de la funcionalidad sustituye a la del borrador.
- Test que lo demuestra: ninguno (solo documentación).
- Spec 002 en `estado: implementada` y este plan con los pasos marcados.
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1088, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (línea base en `develop`: 969).
- [x] Prueba de humo con el perfil `dev`: 13 de 13 pasos como se esperaba (tabla en la PR). El 403 de `:resolve` a otro técnico solo lo cubre `AssignmentIntegrationTest`: los usuarios `dev` traen un único técnico.
- [x] Subagente `spec-verifier` con la ruta de la spec: LISTO; sus tres observaciones de documentación, corregidas.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 (asignar desde `VALIDATED`) → `AssignmentServiceTest.assign_fromValidated_changesStatusCreatesAssignmentStatusChangeEventAndAudit`, `AssignmentControllerTest.assign_withValidRequest_returns200WithIncident`, `AssignmentIntegrationTest.assign_fromValidated_movesToAssignedWithActiveAssignmentAndStatusChange`
  - Criterio 2 (asignar desde `REOPENED`: cierra la anterior) → `AssignmentServiceTest.assign_fromReopened_closesThePreviousAssignmentAndCreatesAnother`, `AssignmentIntegrationTest.assign_fromReopened_closesThePreviousAndCreatesAnActiveOneWithoutTechnician`
  - Criterio 3 (reasignar en `ASSIGNED` sin `changeStatus`) → `AssignmentServiceTest.assign_inAssigned_reassignsWithoutChangeStatusAndWithoutEvent`, `AssignmentIntegrationTest.assign_inAssigned_reassignsStayingAssignedWithoutEvent`
  - Criterio 4 (exactamente una asignación activa) → `AssignmentRepositoryIntegrationTest.save_withSecondActiveAssignment_isRejectedByTheUniqueIndex`, `AssignmentIntegrationTest.assign_inAssigned_reassignsStayingAssignedWithoutEvent`, `AssignmentConcurrencyIntegrationTest.assign_twiceAtOnce_runOneAfterTheOtherAndLeaveOneActiveAssignment`
  - Criterio 5 (departamento inexistente o inactivo → 422 `INVALID_DEPARTMENT`) → `AssignmentServiceTest.assign_withInvalidDepartment_throws422BeforeReadingTheIncident`, `AssignmentControllerTest.assign_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assign_toInactiveOrMissingDepartment_returns422AndChangesNothing`
  - Criterio 6 (cuerpo no válido → 422 `VALIDATION_ERROR`) → `AssignmentControllerTest.assign_withInvalidBody_returns422WithoutCallingService`, `AssignmentIntegrationTest.assign_withInvalidBody_returns422AndChangesNothing`
  - Criterio 7 (estado no asignable → 409 `INVALID_STATUS_TRANSITION`) → `AssignmentServiceTest.assign_inNotAssignableStatus_propagates409AndChangesNothing`, `AssignmentControllerTest.assign_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assign_inNotAssignableStatus_returns409AndChangesNothing`
  - Criterio 8 (incidencia inexistente → 404) → `AssignmentServiceTest.assign_onMissingIncident_propagates404AndChangesNothing`, `AssignmentControllerTest.assign_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assign_onMissingIncident_returns404`
  - Criterio 9 (401 sin sesión; 403 a `CITIZEN`, `TECHNICIAN` y `ADMIN`) → `AssignmentServiceTest.assign_withoutSession_propagates401AndTouchesNothing`, `AssignmentServiceTest.assign_withoutTheRole_propagates403AndTouchesNothing`, `AssignmentControllerTest.assign_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assign_withoutOperatorRole_returns403AndChangesNothing`
  - Criterio 10 (`:start` guarda al técnico) → `StatusChangeServiceTest.start_inAssigned_recordsCurrentUserAsTechnicianOfTheActiveAssignment`, `AssignmentIntegrationTest.start_thenResolve_onlyTheTechnicianWhoAcceptedCanResolve`
  - Criterio 11 (`:resolve` solo del técnico que aceptó) → `StatusChangeServiceTest.resolve_byAnotherTechnician_throws403AndChangesNothing`, `StatusChangeServiceTest.resolve_byTheTechnicianWhoAccepted_resolves`, `AssignmentIntegrationTest.start_thenResolve_onlyTheTechnicianWhoAcceptedCanResolve`
  - Criterio 12 (un `StatusChange` por asignación; ninguna se borra) → `AssignmentIntegrationTest.statusHistory_afterAssignAndReassign_showsOneChangePerAssignmentAndKeepsEveryAssignment`
  - Criterio 13 (`IncidentStatusChanged` solo si cambia el estado) → `AssignmentServiceTest.assign_fromValidated_changesStatusCreatesAssignmentStatusChangeEventAndAudit`, `AssignmentServiceTest.assign_inAssigned_reassignsWithoutChangeStatusAndWithoutEvent`, `AssignmentIntegrationTest.assign_inAssigned_reassignsStayingAssignedWithoutEvent`
  - Criterio 14 (si falla el guardado, nada cambia) → `AssignmentIntegrationTest.assign_whenRecordingTheStatusChangeFails_keepsStatusAndPreviousAssignment`, `AssignmentIntegrationTest.assign_whenRecordingTheAssignmentFails_keepsStatusAndAnswers500NotConflict`
  - Criterio 15 (historial de asignaciones, del más reciente al más antiguo) → `AssignmentRepositoryIntegrationTest.findFirstPageAndAfter_withSeveralAssignments_returnNewestFirst`, `AssignmentServiceTest.history_asStaff_returnsNewestFirst`, `AssignmentControllerTest.history_withDefaults_passesPageSize20AndNullToken`, `AssignmentIntegrationTest.assignmentHistory_asStaff_returnsNewestFirstPaginated`
  - Criterio 16 (`CITIZEN` → 403 en el historial) → `AssignmentServiceTest.history_asCitizen_propagates403BeforeReadingAnything`, `AssignmentControllerTest.history_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assignmentHistory_asOwnerCitizen_returns403`
  - Criterio 17 (historial de una incidencia inexistente → 404) → `AssignmentServiceTest.history_onMissingIncident_propagates404`, `AssignmentControllerTest.history_whenServiceFails_returnsItsStatusAndCode`, `AssignmentIntegrationTest.assignmentHistory_onMissingIncident_returns404`
- [x] `docs/api/openapi.json` regenerado (paso 8): solo añade los 2 endpoints y 3 esquemas.
- [x] `workspace.dsl` y ADR: `workspace.dsl` ya tiene el componente `lifecycle` y no dibuja entidades, y ningún ADR cambia; no aplica.
- [x] La spec pasa a `estado: implementada`.

## ¿Qué haría fallar esto?

- Riesgo 1: dos asignaciones activas → se detecta con el índice único parcial (test del repositorio), el `flush` entre cerrar y crear (`InOrder` en el test del servicio) y el test de concurrencia real.
- Riesgo 2: el choque con el índice da 500 → se detecta con `AssignmentConflictException` en el test del servicio y en el de integración con el espía.
- Riesgo 3: un 409 `ASSIGNMENT_CONFLICT` tapa otro error de base de datos → se detecta con la `CHECK (false)` en `assignments` del criterio 14, que debe dar 500.
- Riesgo 4: una reasignación deja `IN_PROGRESS` sin técnico (`findByIdForUpdate` es la primera lectura) → se detecta con el test de reasignación contra `:start`.
- Riesgo 5: la reasignación publica `IncidentStatusChanged` → se detecta con el criterio 13 y `ApplicationEvents`.
- Riesgo 6: otro técnico resuelve → se detecta con el criterio 11, en servicio e integración.
- Riesgo 7: la auditoría falla con un motivo de 2000 caracteres → se detecta con `LifecycleAuditTest`.
- Riesgo 8: `lifecycle` usa clases internas de otro módulo → se detecta con `ModularityTests`.
- Riesgo 9: la migración no pasa `validate` → se detecta con `BackendApplicationTest` en el paso 1.

## Riesgos y notas

- **Tests cambiados (se dice en la PR):** `LifecycleActionTest` pasa de 7 a 8 acciones; en `StatusChangeServiceTest`, el constructor, `publishedEvent()` filtrando por tipo, los parametrizados sin `ASSIGN` y `requestInfo_inReported_…`, que exige `InformationRequested` y `AuditableAction` y ningún `IncidentStatusChanged`; la fixture de `StatusChangeIntegrationTest.resolve_withoutNote_…`. Ninguna aserción se relaja.
- **`409 INCIDENT_LOCKED`:** `:assign`, `:resolve` y `:request-info` lo pueden devolver ahora (lectura con bloqueo de la #114).
- **Usuarios `dev`:** solo hay un técnico, así que el 403 de `:resolve` a otro técnico se prueba en integración, no en la prueba de humo.
- **D-L11** sigue abierta: cerrarla exige cambiar el listener de comentarios, fuera de esta spec.
