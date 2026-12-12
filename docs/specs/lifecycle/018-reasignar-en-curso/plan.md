# Plan · 018 · Reasignar una incidencia en curso

Spec: [spec.md](spec.md)

Issue: #226 · PR: #331

Cada paso empieza por sus tests (en rojo), después el cambio mínimo y, al final, el comando en verde. Sin migración: la spec no añade tablas ni columnas.

## Pasos

### 0. Dependencias y orden

- La **#317** (`lifecycle/015`) ya está en `develop`: `:assign` con técnico o equipo designado e `IncidentAssigned` con cinco campos, que esta spec no cambia (decisión 7).
- `TechnicianIncidentAccess.canContribute` (`incidents/011`, #192) todavía no está en `develop`: el criterio 7 queda para esa PR, que ya lee la asignación vigente (supuesto de la spec). Aquí se prueba el `:resolve` del técnico anterior (criterio 6).
- **Cambio en `incidents` (P2), declarado para que lo revise Fernando:** `IncidentStatus.canTransitionTo` y su test (paso 1; spec `incidents/002`, criterio 1).
- Verificar: `git grep -n "designatedTeamId" origin/develop -- src/main/java/com/urbanpulse/backend/lifecycle/IncidentAssigned.java`.
- [x] Hecho

### 1. `IN_PROGRESS → ASSIGNED` en `IncidentStatus` (criterio 12, en `incidents`)

- Ficheros: `incidents/IncidentStatus.java` y `IncidentStatusTest.java`: la tabla de permitidas gana `IN_PROGRESS->ASSIGNED` y el recuento pasa de 9 a 10 de los 64 pares.
- Verificar: `./mvnw -q -Dtest=IncidentStatusTest test`.
- [x] Hecho

### 2. `:assign` desde `IN_PROGRESS` y evento interno de retirada (criterios 1 a 3, 5, 13, 14, 19 y 20)

- Ficheros:
  - `lifecycle/AssignmentService.java`: guarda el `technicianId` de la asignación que cierra si el origen es `IN_PROGRESS`; lo pasa a la auditoría y publica `AssignmentWithdrawn` al final, salvo si es el técnico designado en la nueva.
  - `lifecycle/notification/AssignmentWithdrawn.java` (nuevo): evento interno de `lifecycle` (subpaquete, no es API pública).
  - `lifecycle/LifecycleAudit.java`: "Técnico anterior: <id>" después del técnico o equipo designado.
- Tests primero: `AssignmentServiceTest` (desde `IN_PROGRESS`: cambia el estado, cierra la de T1, nueva sin técnico, `IncidentStatusChanged`, `AssignmentWithdrawn`; sin evento de retirada si T1 es el designado o si el origen no es `IN_PROGRESS`; métrica) y `LifecycleAuditTest` (detalle con el técnico anterior).
- Verificar: `./mvnw -q -Dtest=AssignmentServiceTest,LifecycleAuditTest test`.
- [x] Hecho

### 3. Aviso de retirada (criterios 15 a 17)

- Ficheros: `lifecycle/notification/NotificationListener.java` (`on(AssignmentWithdrawn)`), `NotificationMessages.java` (`withdrawn`) y `EventKeys.java` (`AssignmentWithdrawn:<incidentId>:<occurredAt>`).
- Tests primero: `NotificationListenerTest`, `NotificationMessagesTest` y `EventKeysTest`.
- Verificar: `./mvnw -q -Dtest=NotificationListenerTest,NotificationMessagesTest,EventKeysTest test`.
- [x] Hecho

### 4. Contrato y web (criterios 9 a 11)

- Ficheros: `lifecycle/web/AssignmentController.java` (descripción de `:assign`) y `docs/api/openapi.json` regenerado.
- Tests: `AssignmentControllerTest` (200 desde `IN_PROGRESS`) y `OpenApiContractTest`.
- Verificar: `./mvnw -q -Dtest=AssignmentControllerTest test` y `./mvnw -q -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- [x] Hecho

### 5. Integración (criterios 1, 4, 6, 8, 13, 15 a 18 y 24)

- Fichero: `lifecycle/ReassignInProgressIntegrationTest.java` (nuevo, Testcontainers): T1 empieza → el operador reasigna → `:resolve` de T1 da 409 → `:start` del técnico nuevo y su `:resolve` dan 200; historial de asignaciones y de estados; avisos de retirada y de asignación; aviso al ciudadano; métrica; y, en `AssignmentConcurrencyIntegrationTest`, `:assign` y `:resolve` simultáneos. Que un evento reenviado no duplique el aviso (criterio 16) lo prueba `NotificationListenerTest` sobre el `insertIfAbsent` con la clave propia del evento.
- Verificar: `./mvnw -q -Dtest=ReassignInProgressIntegrationTest,ModularityTests test`.
- [x] Hecho

### 6. Frontend del operador (criterios 21 a 23)

- Ficheros: `availableActions.ts` (`IN_PROGRESS: ['set-priority', 'assign']`), `ReasonForm.tsx` (texto opcional antes de los botones, asociado al formulario con `aria-describedby`), `AssignForm.tsx` (el aviso si la incidencia está en curso) y `StaffActionPanel.tsx` (le pasa el estado).
- Tests: `availableActions.test.ts`, `StaffActionPanel.test.tsx` y `AssignForm.test.tsx`.
- Verificar: `cd frontend && npm run lint && npm run build && npx vitest run src/features/lifecycle`.
- [x] Hecho

### 7. Documentación

- `docs/specs/lifecycle/deuda-tecnica.md` (D-L7 cerrada), `.agents/context/domain.md` (regla 5 y diagrama), `docs/specs/lifecycle/README.md`, nota 8b de la spec 001 y `CHANGELOG.md`.
- [x] Hecho
