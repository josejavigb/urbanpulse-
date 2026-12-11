# Plan · 016 · El ciudadano confirma la resolución

Spec: [spec.md](spec.md)

Todo el backend es de `lifecycle` (P3), salvo la etiqueta de auditoría de `adminMessages.ts` (P1, una línea; la revisa Nacho, como dice "Impacto en otros módulos"). El frontend de la tarjeta es de P3 (`ReopenAction`); el criterio 15 se prueba en el test del montaje de P5 (`IncidentActions.test.tsx`), sin tocar `IncidentActions.tsx`.

## Pasos

### 1. Acción `CONFIRM` en `LifecycleAction`

- Ficheros: `lifecycle/LifecycleAction.java`, `LifecycleActionTest.java`.
- Test que lo demuestra: la tabla de `LifecycleActionTest` con `CONFIRM` (destino `CLOSED`, sin motivo, solo `CITIZEN`, código `INCIDENT_CONFIRMED`) y nueve acciones (decisiones 3 y 7).
- Verificar: `./mvnw -q -Dtest=LifecycleActionTest test`
- [x] Hecho

### 2. `StatusChangeService.confirm`

- Ficheros: `lifecycle/StatusChangeService.java`, `StatusChangeServiceTest.java`.
- Test que lo demuestra (criterios 1, 5 y 7, unitarios): el orden rol → propiedad → `changeStatus`; el `StatusChange` con el actor y el motivo fijo; el evento con el mismo actor; el 404 de una ajena y el 409 fuera de `RESOLVED` sin guardar nada ni publicar.
- Verificar: `./mvnw -q -Dtest=StatusChangeServiceTest test`
- [x] Hecho

### 3. `POST /api/v1/incidents/{id}:confirm` y contrato

- Ficheros: `lifecycle/web/IncidentLifecycleController.java`, `IncidentLifecycleControllerTest.java`, `LifecycleOpenApiErrorsIntegrationTest.java`, `docs/api/openapi.json`.
- Test que lo demuestra: `:confirm` en las acciones sin cuerpo del test web (200, 401, 403, 404, 409) y un id no numérico da 400 `MALFORMED_REQUEST` (criterios 5, 6, 7 y 8); la tabla de errores del contrato (criterio 12) y `OpenApiContractTest` con la instantánea regenerada.
- Verificar: `./mvnw -q -Dtest='IncidentLifecycleControllerTest,LifecycleOpenApiErrorsIntegrationTest,OpenApiContractTest' test` (la instantánea, con `-DupdateSnapshot=true` una vez).
- [x] Hecho

### 4. De punta a punta con PostgreSQL

- Ficheros: `StatusChangeIntegrationTest.java`, `NotificationIntegrationTest.java`, `StatusChangeMetricsIntegrationTest.java`, `AutoCloseIntegrationTest.java`.
- Test que lo demuestra:
  - `StatusChangeIntegrationTest`: criterio 1 (estado, `StatusChange`, evento), 2 (auditoría `INCIDENT_CONFIRMED`), 5 (409 desde `IN_PROGRESS` y `CLOSED`), 6 (403 para `OPERATOR`, `TECHNICIAN`, `ADMIN` y `AUDITOR`, por HTTP con el `requireAnyRole` simulado como el real), 7 (404 ajena o inexistente), 9 (`:reopen` del ciudadano: 422 sin motivo, 200 con motivo) y 11 (`:close` del operador y después `:confirm`, 409).
  - `NotificationIntegrationTest`: criterio 3.
  - `StatusChangeMetricsIntegrationTest`: criterio 4.
  - `AutoCloseIntegrationTest`: criterio 10.
- Verificar: `./mvnw -q -Dtest='StatusChangeIntegrationTest,NotificationIntegrationTest,StatusChangeMetricsIntegrationTest,AutoCloseIntegrationTest' test`
- Estos tests pasan en verde en cuanto existe el paso 3: prueban el camino común, que no cambia (decisión 3). Se comprueba que fallan si se quita `:confirm` del controlador.
- [x] Hecho

### 5. Frontend: "Sí, está resuelta" en la tarjeta "¿Sigue igual?"

- Ficheros: `frontend/src/features/lifecycle/lifecycleApi.ts` (`'confirm'` como acción sin cuerpo), `ReopenAction.tsx`, `ReopenAction.test.tsx`, `lifecycleApi.test.ts`, `frontend/src/features/incidents/detail/IncidentActions.test.tsx` (solo el test del criterio 15), `frontend/src/features/identity/admin/adminMessages.ts` (etiqueta `INCIDENT_CONFIRMED`) y `frontend/src/api/generated/api.ts` si el generador lo cambia.
- Test que lo demuestra: criterios 13 (confirmar llama a `:confirm`, aviso y `onChanged`; cancelar no llama), 14 (409 muestra el texto de `INVALID_STATUS_TRANSITION`) y 15 (no aparece fuera de `RESOLVED`, en una ajena ni para el personal).
- Verificar: `cd frontend && npx vitest run src/features/lifecycle/ReopenAction.test.tsx src/features/lifecycle/lifecycleApi.test.ts src/features/incidents/detail/IncidentActions.test.tsx`
- [x] Hecho

### 6. Cierre: deuda, CHANGELOG y estado

- Ficheros: `docs/specs/lifecycle/deuda-tecnica.md` (D-L17 resuelta), `CHANGELOG.md`, `spec.md` (`implementada`), este plan.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`.
- [x] Hecho

## Verificación final

- [x] Suite completa del backend: la ejecuta el CI al hacer push (acordado con el equipo); el resultado va en la descripción de la PR.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `StatusChangeServiceTest.confirm_asOwner_*` y `StatusChangeIntegrationTest.confirm_asOwnerCitizen_closesAndRecordsChange`
  - Criterio 2 → `StatusChangeIntegrationTest.confirm_asOwnerCitizen_auditsIncidentConfirmed`
  - Criterio 3 → `NotificationIntegrationTest.confirm_citizenConfirmsOwnIncident_isNotNotified`
  - Criterio 4 → `StatusChangeMetricsIntegrationTest.confirm_*`
  - Criterio 5 → `StatusChangeServiceTest.confirm_outsideResolved_*`, `IncidentLifecycleControllerTest` (409) y `StatusChangeIntegrationTest.confirm_outsideResolved_returns409AndChangesNothing`
  - Criterio 6 → `StatusChangeIntegrationTest.confirm_asStaffOrAuditor_returns403AndChangesNothing` e `IncidentLifecycleControllerTest` (403)
  - Criterio 7 → `StatusChangeServiceTest.confirm_onOthersIncident_*` y `StatusChangeIntegrationTest.confirm_onOthersOrMissingIncident_returns404AndChangesNothing`
  - Criterio 8 → `IncidentLifecycleControllerTest` (401 sin sesión), `confirm_withInvalidToken_returns401` y `confirm_withNonNumericId_returns400WithoutCallingService`
  - Criterio 9 → `StatusChangeIntegrationTest.reopen_asOwnerCitizenFromResolved_requiresReason`
  - Criterio 10 → `AutoCloseIntegrationTest.closeExpired_confirmedByTheCitizen_leavesItAlone` y el criterio 1 de la spec 006
  - Criterio 11 → `StatusChangeIntegrationTest.confirm_afterTheOperatorCloses_returns409`
  - Criterio 12 → `LifecycleOpenApiErrorsIntegrationTest` y `OpenApiContractTest`
  - Criterios 13 y 14 → `ReopenAction.test.tsx`
  - Criterio 15 → `IncidentActions.test.tsx`
- [x] `docs/api/openapi.json` regenerado.
- [x] `workspace.dsl` y ADR: sin cambios (no cambia la estructura).

## ¿Qué haría fallar esto?

- Que `:confirm` deje pasar a otro ciudadano → lo detectan los 404 del unitario y de integración.
- Que el plazo cierre otra vez una confirmada → lo detecta el criterio 10.
- Que un 409 cuente en la métrica → lo detecta el criterio 4.
- Que el AUDITOR pueda confirmar si un día hereda permisos → lo detecta el criterio 6 por HTTP.

## Riesgos y notas

- El texto del aviso previo al cierre de la #330 ("si no la reabres") pasa a "confírmala o reábrela" en la PR que entre segunda (spec, "Impacto en otros módulos").
