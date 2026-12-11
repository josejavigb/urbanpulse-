# Plan · 015 · Asignar a un técnico o a un equipo del departamento

Spec: [spec.md](spec.md)

Issue: #301 · PR: #317

Cada paso empieza por sus tests (en rojo), después el cambio mínimo y, al final, el comando en verde. Sin índices nuevos: ninguna consulta nueva filtra por `designated_technician_id` ni por `designated_team_id`, y solo se añadiría uno si una medición con la carga por SQL (`EXPLAIN ANALYZE`) lo justifica.

## Pasos

### 0. Dependencias y orden

- La **#327** (`identity/014` y `frontend/020`) ya está en `develop` (2026-12-11). Usa de ella:
  - la fachada `UserDirectory.departmentOfTeam(teamId)` y `UserDirectory.memberIdsOf(teamId)`;
  - `GET /api/v1/departments/{id}/technicians` (`TechnicianSummary`) y `GET /api/v1/departments/{id}/teams` (`TeamResponse`);
  - su migración `V202612081600__identity_create_teams.sql`, para fijar el instante de la nuestra;
  - su cliente del frontend `fetchDepartmentTechnicians` y los tipos `TeamMember` y `Team` (`identity/admin/adminApi.ts`);
  - el campo `teamIds` de `GET /api/v1/users/me` (decisión 11 de `identity/014`), para el botón "Empezar" con equipo (paso 12, Q-5).
- **Lo que no depende de la #327** (pasos 1, 2, 4 y la parte de técnico de los pasos 6, 7 y 8): solo usa `UserDirectory.departmentIdsOf` y `technicianIdsIn`, que ya están en `develop`. Se podría adelantar si el equipo lo pide, pero por defecto no: el contrato y la instantánea OpenAPI se regenerarían dos veces y el frontend de la parte A necesita igualmente el listado de técnicos de la #327.
- **Lo que sí depende** (pasos 3, 5, la parte de equipo de 6, 7, 8 y 9, y 10 a 12).
- **Fuera de este plan:** la regla de aportar (Q-4). La implementa `lifecycle` en `TechnicianIncidentAccess.canContribute` cuando esa interfaz exista (paso 2 del plan de `incidents/011`, #192). Hoy no está en `develop`: queda como dependencia de la #192.
- Verificar: `git fetch origin && git log origin/develop --oneline | grep -i team` muestra la #327 fusionada, y `git grep -n "memberIdsOf" origin/develop -- src/main/java` encuentra la fachada.
- [x] Hecho

### 1. Migración y entidad `Assignment` (datos, criterios 6 y 32)

- Depende de la #327: no (solo el instante de la migración, que tiene que ser posterior a `V202612081600`).
- Ficheros:
  - `src/main/resources/db/migration/V202612111200__lifecycle_add_assignment_designated_technician_and_team.sql` (nuevo): las dos columnas y `assignments_designated_one_check`, tal como están en la spec. Posterior a la última de `develop` (`V202612081600`); ninguna PR abierta trae aún su migración (la #330 la fija en su build). Se vuelve a comprobar el instante contra `develop` y las PR abiertas antes de cada push.
  - `lifecycle/domain/Assignment.java`: campos `designatedTechnicianId` y `designatedTeamId`, nulos, y una fábrica que rechaza los dos a la vez (`IllegalArgumentException`).
- Tests primero:
  - `AssignmentTest.create_withTechnicianAndTeam_throws`, `create_withDesignatedTechnician_keepsTechnicianIdNull`.
  - `AssignmentRepositoryIntegrationTest.save_withDesignatedTechnician_roundTrips`, `save_withDesignatedTeam_roundTrips` y `insert_withBoth_violatesCheckConstraint` (SQL nativo, para probar la restricción en la base de datos).
- Verificar: `./mvnw -Dtest=AssignmentTest,AssignmentRepositoryIntegrationTest test` (con `ddl-auto: validate`, si la entidad no cuadra no arranca).
- [x] Hecho

### 2. `:assign` con técnico (criterios 6 a 12)

- Depende de la #327: no.
- Ficheros:
  - `lifecycle/InvalidTechnicianException.java` (nuevo): 422 `INVALID_TECHNICIAN`.
  - `lifecycle/AssignmentService.java`: `assign` recibe el técnico y el equipo designados; comprueba el técnico con `departmentIdsOf` después del departamento y antes de leer la incidencia; guarda la designación en la asignación nueva (también al reasignar).
  - `lifecycle/web/AssignRequest.java` y `AssignmentController.java`: `technicianId` y `teamId` opcionales, nunca los dos (`@AssertTrue`, 422 `VALIDATION_ERROR`).
- Tests primero (`AssignmentServiceTest`):
  - `assign_withTechnicianOfDepartment_storesDesignatedTechnician` (6) y `assign_withoutTechnician_storesNoDesignation` (7).
  - `assign_withTechnicianNotInDepartment_throwsInvalidTechnicianAndChangesNothing` (8): otro departamento, no técnico, inexistente; sin estado, asignación, `StatusChange`, eventos ni auditoría.
  - `assign_errorOrder_departmentBeforeTechnicianBeforeIncident` (9).
  - `assign_whenDepartmentLookupFails_propagatesAndChangesNothing` (10).
  - `reassign_changesOrRemovesDesignatedTechnician` (11) y `assign_fromReopened_withTechnician_storesDesignation` (12).
- Verificar: `./mvnw -Dtest=AssignmentServiceTest test`
- [x] Hecho

### 3. `:assign` con equipo (parte B)

- Depende de la #327: sí (`departmentOfTeam` y `memberIdsOf`).
- Ficheros: `lifecycle/InvalidTeamException.java` (nuevo, 422 `INVALID_TEAM`) y `AssignmentService.java`.
- Tests primero (`AssignmentServiceTest`, con `UserDirectory` simulado):
  - `assign_withTeamOfDepartment_storesDesignatedTeam`.
  - `assign_withTeamOfOtherDepartmentInactiveOrUnknown_throwsInvalidTeam` (`departmentOfTeam` vacío o distinto) y `assign_withTeamWithoutMembers_throwsInvalidTeam`; los dos sin cambiar nada.
  - `assign_whenTeamLookupFails_propagatesAndChangesNothing` (500).
  - `assign_errorOrder_teamAtSamePointAsTechnician`.
  - `reassign_fromTeamToTechnicianOrDepartment_replacesDesignation`.
- Verificar: `./mvnw -Dtest=AssignmentServiceTest test`
- [x] Hecho

### 4. `:start` del técnico designado (criterios 13 a 17)

- Depende de la #327: no.
- Ficheros: `lifecycle/StatusChangeService.java` (`start`: además del departamento, si hay técnico designado, tiene que ser él; todo con la asignación activa leída en la misma petición, con bloqueo).
- Tests primero (`StatusChangeServiceTest`):
  - `start_byDesignatedTechnician_movesToInProgressAndAccepts` (13).
  - `start_byOtherTechnicianOfDepartment_throwsForbiddenAndChangesNothing` (14).
  - `start_byDesignatedTechnicianNoLongerInDepartment_throwsForbidden` (15).
  - `start_withoutDesignation_anyTechnicianOfDepartment` (16).
  - `start_errorOrder_roleNotFoundConflictThenForbidden` (17).
  - `start_afterReassignment_usesCurrentAssignmentNotPrevious` (Q-4: la reasignación se aplica en la siguiente petición).
- Verificar: `./mvnw -Dtest=StatusChangeServiceTest test`
- [x] Hecho

### 5. `:start` de los miembros del equipo designado (parte B)

- Depende de la #327: sí.
- Ficheros: `StatusChangeService.java` (con equipo designado, el técnico tiene que estar en `memberIdsOf(teamId)` en el momento de la petición).
- Tests primero (`StatusChangeServiceTest`):
  - `start_byTeamMember_succeeds` y `start_byNonMemberOfDepartment_throwsForbidden`.
  - `start_withInactiveOrEmptyTeam_throwsForbiddenForEveryone` (como un departamento de baja).
  - `start_byTechnicianWhoLeftTeam_throwsForbidden` y `start_byTechnicianWhoJoinedTeam_succeeds` (miembros actuales, Q-4).
  - `start_whenMembersLookupFails_propagatesAndChangesNothing`.
- Verificar: `./mvnw -Dtest=StatusChangeServiceTest test`
- [x] Hecho

### 6. `IncidentAssigned` con los dos campos y auditoría (criterios 18 y 23)

- Depende de la #327: no para el técnico; el equipo solo usa su id.
- Ficheros:
  - `lifecycle/IncidentAssigned.java`: `designatedTechnicianId` y `designatedTeamId` al final, con su Javadoc.
  - `AssignmentService.java` (publica los dos) y `lifecycle/LifecycleAudit.java` ("Técnico: T" o "Equipo: E" después del departamento).
  - `lifecycle/notification/EventKeys.java`: la clave no cambia; solo se adapta la construcción en sus tests.
- Tests primero:
  - `AssignmentServiceTest.assign_withTechnician_publishesDesignatedTechnician`, `assign_withTeam_publishesDesignatedTeam` y `assign_withoutDesignation_publishesNulls` (18).
  - `LifecycleAuditTest.assigned_withTechnician_includesTechnician`, `assigned_withTeam_includesTeam` y `assigned_withoutDesignation_unchanged` (23).
  - `EventKeysTest`: la clave ignora los campos nuevos (misma clave con o sin designación).
- Verificar: `./mvnw -Dtest=AssignmentServiceTest,LifecycleAuditTest,EventKeysTest test`
- [x] Hecho

### 7. Avisos al designado o a cada miembro, idempotentes (criterios 19 a 22)

- Depende de la #327: la parte del equipo, sí.
- Ficheros: `lifecycle/notification/NotificationListener.java` (`on(IncidentAssigned)`: técnico → solo él; equipo → `memberIdsOf`; ninguno → `technicianIdsIn`, como ahora; equipo de baja o vacío → nadie y el evento se da por procesado) y `NotificationMessages.java` (mensaje nuevo "Se te ha asignado la incidencia: «<título>»").
- Tests primero:
  - `NotificationListenerTest.onAssigned_withTechnician_notifiesOnlyHimWithoutQueryingDepartment` (19) y `onAssigned_withoutDesignation_notifiesDepartment` (20).
  - `NotificationListenerTest.onAssigned_withTeam_notifiesEachMember`, `onAssigned_withInactiveOrEmptyTeam_notifiesNobody` y `onAssigned_whenMembersLookupFails_throws`.
  - `NotificationMessagesTest.assignedToYou`.
  - `NotificationListenerIntegrationTest.onAssigned_redelivered_noSecondNotificationOrEmail` (21, técnico y equipo), `onAssigned_afterPartialFailure_retryCompletesWithoutDuplicates` y `reassign_notifiesOnlyNewDesignee` (22).
- Verificar: `./mvnw -Dtest=NotificationListenerTest,NotificationMessagesTest,NotificationListenerIntegrationTest test`
- [x] Hecho

### 8. Web, ProblemDetail y contrato OpenAPI (criterios 29, 30 y 32)

- Depende de la #327: no para el técnico; `INVALID_TEAM` aparece al hacer el paso 3.
- Ficheros: `lifecycle/AssignmentResponse.java` (campos nuevos al final), `web/AssignmentController.java`, `docs/api/openapi.json` (regenerada).
- Tests primero:
  - `AssignmentControllerTest`: 401, 403, 422 `VALIDATION_ERROR` (técnico y equipo a la vez), 422 `INVALID_TECHNICIAN` y 422 `INVALID_TEAM`, todos con ProblemDetail, `code` y `requestId`.
  - `IncidentLifecycleControllerTest.start_byNonDesignatedTechnician_returns403ProblemDetail`.
  - `LifecycleOpenApiErrorsIntegrationTest`: `:assign` documenta `INVALID_TECHNICIAN` e `INVALID_TEAM`.
  - `GET /incidents/{id}/assignments` devuelve `designatedTechnicianId` y `designatedTeamId`.
- Verificar: `./mvnw -Dtest=AssignmentControllerTest,IncidentLifecycleControllerTest,LifecycleOpenApiErrorsIntegrationTest test`, después `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y `./mvnw -Dtest=OpenApiContractTest test`.
- [x] Hecho

### 9. Integración con Testcontainers (criterio 31 y parte B)

- Depende de la #327: sí, para el flujo con equipo (usa sus tablas reales).
- Ficheros: `src/test/java/com/urbanpulse/backend/lifecycle/DesignatedAssignmentIntegrationTest.java` (nuevo).
- Tests primero:
  - `assignToTechnician_notifiesOnlyHim_otherTechnicianGets403_designeeStarts`.
  - `reassignWithoutTechnician_notifiesDepartment_anyTechnicianStarts`.
  - `assignToTeam_notifiesEachMember_nonMemberGets403_memberStarts`.
  - `teamDeactivatedWithOpenAssignment_everyoneGets403_reassignmentWorks`.
  - `reassignedWithSameToken_previousDesigneeGets403` (Q-4).
- Verificar: `./mvnw -Dtest=DesignatedAssignmentIntegrationTest,AssignmentIntegrationTest,TechnicianDepartmentScopeIntegrationTest test`
- [x] Hecho

### 10. Frontend: tipos y cliente

- Depende de la #327: sí (los dos listados).
- Ficheros: `frontend/src/api/generated/api.d.ts` (`npm run generate:api`), `frontend/src/features/lifecycle/lifecycleApi.ts` (`assign` con `technicianId` o `teamId` opcional; `fetchActiveDepartmentTeams`, sin `includeInactive`, porque el `listDepartmentTeams` de la #327 pide también los de baja y es solo para `ADMIN`; los técnicos, con el `fetchDepartmentTechnicians` que ya deja la #327 en `identity/admin/adminApi.ts`, sin duplicarlo).
- Tests primero (`lifecycleApi.test.ts`, con MSW): `assign` sin designación no envía los campos; con técnico envía solo `technicianId`; con equipo, solo `teamId`; `fetchActiveDepartmentTeams` pide `/departments/{id}/teams` sin `includeInactive`.
- Verificar: `cd frontend && npm run generate:api && npm test -- src/features/lifecycle/lifecycleApi.test.ts`
- [x] Hecho

### 11. Frontend: `AssignForm` (criterios 24 a 27 y parte B)

- Depende de la #327: sí.
- Ficheros: `frontend/src/features/lifecycle/AssignForm.tsx` y `AssignForm.test.tsx` (nuevo).
- Tests primero (Vitest, Testing Library y MSW):
  - Al elegir departamento se piden técnicos y equipos; "Cualquiera del departamento" por defecto; al cambiar de departamento se borra la elección y se recarga (24).
  - Con técnico envía `technicianId`; con equipo, `teamId`; elegir uno vacía el otro; con "Cualquiera", ninguno (25 y parte B).
  - 422 `INVALID_TECHNICIAN` o `INVALID_TEAM`: error en su campo y el formulario sigue abierto (26).
  - Fallo de carga o lista vacía: aviso en el campo y se puede asignar solo al departamento (27).
- Verificar: `cd frontend && npm test -- src/features/lifecycle/AssignForm.test.tsx`
- [x] Hecho

### 12. Frontend: "Empezar" en `StaffActionPanel` (criterio 28 y parte B)

- Depende de la #327: sí, para el equipo (`teamIds` de `GET /api/v1/users/me`, decisión Q-5).
- Ficheros: `frontend/src/features/lifecycle/StaffActionPanel.tsx` (`useCanStart` usa también `designatedTechnicianId` y `designatedTeamId` de la asignación activa, y el `id`, los `departments` y los `teamIds` del usuario de la sesión, que ya trae `/users/me`) y `StaffActionPanel.test.tsx`. La regla: con técnico designado, solo si es él; con equipo designado, solo si `teamIds` incluye ese equipo; sin designación, la de la spec 010; y en todos los casos, con el departamento de la asignación entre sus `departments`. Si `/users/me` llega sin `teamIds`, cuenta como lista vacía (no se muestra con equipo).
- Tests primero (con MSW, el usuario de la sesión con sus `departments` y `teamIds`):
  - Otro técnico designado: no ve "Empezar" aunque sea del departamento; el designado, sí; sin designación, la regla de la spec 010 (28).
  - Equipo designado: lo ve un técnico del departamento con ese equipo en `teamIds`; no lo ve un técnico del departamento que no es el designado ni tiene ese equipo en `teamIds` (por ejemplo, con `teamIds` vacío o con otro equipo) (parte B, Q-5).
  - Falla la carga de `/users/me`: no se muestra "Empezar" y la pantalla no se rompe (spec 010, criterio 22).
  - Un 403 de `:start` muestra el error y no rompe la pantalla: el servidor sigue decidiendo.
- Verificar: `cd frontend && npm test -- src/features/lifecycle/StaffActionPanel.test.tsx`
- [x] Hecho

### 13. Datos de la demo y de volumen

- Depende de la #327: no.
- Ficheros: ninguno. `scripts/demo-data` (`lib/plan.mjs`) y `scripts/volume-data` asignan sin técnico ni equipo, que sigue siendo válido; la nueva restricción no les afecta porque dejan las dos columnas nulas.
- Test que lo demuestra: sus suites siguen en verde, y `VolumeDataIntegrationTest` pasa con la migración nueva.
- Verificar: `node --test 'scripts/demo-data/**/*.test.mjs'`, `node --test 'scripts/volume-data/**/*.test.mjs'` y `./mvnw -Dtest=VolumeDataIntegrationTest test`
- [x] Hecho

### 14. Documentación, deuda y cierre

- Ficheros:
  - `CHANGELOG.md`: entrada en `[Unreleased]` (asignar a un técnico o a un equipo, errores `INVALID_TECHNICIAN` e `INVALID_TEAM` y los campos nuevos de `AssignmentResponse` e `IncidentAssigned`).
  - `docs/specs/lifecycle/deuda-tecnica.md`: **D-L4** pasa a cerrada (técnico, equipos de `identity/014` y parte B). Ninguna entrada nueva.
  - `docs/specs/lifecycle/README.md` y el `estado` de la spec (`implementada`).
- Test que lo demuestra: la suite completa y la revisión contra la spec.
- Verificar: `./mvnw -B verify`; `cd frontend && npm ci && npm run lint && npm run build && npm test`; subagente `spec-verifier` con la ruta de la spec y `/code-review` sobre el diff.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: lo ejecuta el CI de la PR #317; en local, los tests de cada paso y `ModularityTests`
- [x] `cd frontend && npm run lint && npm run build && npm test` en verde
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 5 → spec `identity/014` (PR #327)
  - Criterio 6 → `AssignmentServiceTest.assign_withTechnicianOfDepartment_storesDesignatedTechnician`, `AssignmentRepositoryIntegrationTest.save_withDesignatedTechnician_roundTrips`
  - Criterio 7 → `AssignmentServiceTest.assign_withoutTechnician_storesNoDesignation`
  - Criterio 8 → `AssignmentServiceTest.assign_withTechnicianNotInDepartment_throwsInvalidTechnicianAndChangesNothing`
  - Criterio 9 → `AssignmentServiceTest.assign_errorOrder_departmentBeforeTechnicianBeforeIncident`
  - Criterio 10 → `AssignmentServiceTest.assign_whenDepartmentLookupFails_propagatesAndChangesNothing`
  - Criterio 11 → `AssignmentServiceTest.reassign_changesOrRemovesDesignatedTechnician`
  - Criterio 12 → `AssignmentServiceTest.assign_fromReopened_withTechnician_storesDesignation`
  - Criterios 13 a 17 → `StatusChangeServiceTest` (paso 4)
  - Criterio 18 → `AssignmentServiceTest.assign_withTechnician_publishesDesignatedTechnician`, `assign_withoutDesignation_publishesNulls`
  - Criterios 19 y 20 → `NotificationListenerTest` (paso 7)
  - Criterios 21 y 22 → `NotificationListenerIntegrationTest` (paso 7)
  - Criterio 23 → `LifecycleAuditTest` (paso 6)
  - Criterios 24 a 27 → `AssignForm.test.tsx`
  - Criterio 28 → `StaffActionPanel.test.tsx`
  - Criterios 29 y 30 → pasos 2 a 8
  - Criterio 31 → `DesignatedAssignmentIntegrationTest` (también 8, la parte B y Q-4 de punta a punta)
  - Criterio 32 → `./mvnw -B verify` y las órdenes del frontend
  - Parte B → pasos 3, 5, 7, 9, 11 y 12 (`assign_withTeam…`, `start_byTeamMember…`, `onAssigned_withTeam…`, `assignToTeam…`, `teamDeactivatedWithOpenAssignment…`)
  - Q-4 en lo que es de `lifecycle` → `start_afterReassignment_usesCurrentAssignmentNotPrevious`, `start_byTechnicianWhoLeftTeam_throwsForbidden`, `reassignedWithSameToken_previousDesigneeGets403`
- [x] `docs/api/openapi.json` regenerado
- [x] `workspace.dsl` y ADR: no cambian (sin módulo, tecnología ni dependencia nuevos; `lifecycle` → `identity` ya existe)

## Prueba a 360 px

Automática con Playwright, fuera del repositorio, contra el backend con el perfil `dev` y una base de datos propia (borrada al terminar). Antes de empezar, `tecnico3` sale de la "Brigada de alumbrado" para tener un técnico del departamento que no es del equipo. Dos incidencias validadas en "Alumbrado público": una se asigna a `tecnico3` y otra a la "Brigada de alumbrado" (miembro: `tecnico`).

| # | Quién | Paso | Resultado |
|---|---|---|---|
| 1 | Operador | Elige "Alumbrado público" y un técnico; el equipo queda vacío | OK |
| 2 | Operador | Confirma: "Incidencia asignada." y la asignación activa guarda `designatedTechnicianId` | OK |
| 3 | Operador | Elige el equipo en la otra incidencia | OK |
| 4 | Operador | Confirma: la asignación activa guarda `designatedTeamId` | OK |
| 5 | `tecnico3` (designado) | Ve "Empezar" | OK |
| 6 | `tecnico` (mismo departamento, no designado) | No ve "Empezar" | OK |
| 7 | `tecnico` (miembro del equipo) | Ve "Empezar" en la del equipo | OK |
| 8 | `tecnico3` (mismo departamento, fuera del equipo) | No ve "Empezar" en la del equipo | OK |
| 9 | `tecnico3` | Avisos: solo "Se te ha asignado la incidencia: «…»" | OK (\*) |
| 10 | `tecnico` | Avisos: solo "Nueva incidencia asignada a tu equipo: «…»" | OK (\*) |
| 11 | `tecnico3` | "Empezar" → "Confirmar": "Incidencia empezada." | OK |

En todos los pasos, sin desbordamiento horizontal (360/360) y sin errores en la consola. (\*) La comprobación automática marca en Avisos la casilla "Recibir también por correo" (24 px): es de la spec 005, no de esta, y su etiqueta ocupa toda la fila.

## ¿Qué haría fallar esto?

- La #327 cambia la fachada (nombres o semántica de `departmentOfTeam`/`memberIdsOf`) o las rutas → se detecta al compilar el paso 3 y con `ModularityTests`; se adapta el plan antes de seguir.
- La migración con un instante anterior a otra ya integrada → Flyway falla al arrancar los tests de integración; se comprueba el instante antes de cada push.
- Una reasignación que no se aplica hasta renovar el token (Q-4) → `start_afterReassignment_usesCurrentAssignmentNotPrevious` y `reassignedWithSameToken_previousDesigneeGets403`.
- Avisos repetidos al reentregar el evento o tras un fallo parcial con equipo → `NotificationListenerIntegrationTest` (paso 7).
- `search` se rompe al cambiar la forma de `IncidentAssigned` → `./mvnw -B verify` (hoy `search` no lo consume; cuando lo haga, ignora los campos nuevos, Q-3).

## Riesgos y notas

- **Decidido (Q-5): el frontend sabe si el técnico es miembro del equipo designado por los `teamIds` de `GET /api/v1/users/me`.** Los añade `identity/014` (decisión 11, PR #327, ya en `develop`), porque `GET /api/v1/departments/{id}/teams` es solo para `OPERATOR` y `ADMIN`. `StaffActionPanel` muestra "Empezar" al designado o a los miembros del equipo designado; el servidor sigue siendo quien decide (403). Como los `teamIds` se leen al cargar la sesión, un cambio de equipo no se ve en el botón hasta recargar; el servidor decide con los miembros actuales.
- La regla de aportar (Q-4) la aplica `incidents` con `TechnicianIncidentAccess.canContribute`, que aún no existe. Hasta entonces, el detalle del técnico (`useTechnicianAssignment`, de `incidents`) solo considera "suya" la incidencia que empezó: es de la #192, no de este plan.
- Dos llamadas más a `identity` por `:start` con equipo (`memberIdsOf`) y una por aviso: en el mismo proceso, sin red. No se añaden índices; si la carga por SQL mostrara lo contrario, se mide con `EXPLAIN ANALYZE` antes de proponer uno.
- `IncidentAssigned` cambia de forma: las publicaciones antiguas sin completar en el registro JDBC se deserializan con los campos nuevos a nulo (asignación a todo el departamento), que es el comportamiento anterior.
