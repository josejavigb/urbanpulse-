# Plan · search/011 · Orden elegible y páginas llenas en la bandeja

Spec: [spec.md](spec.md) · Issue: #204

## Pasos

### 1. Consultas por fecha en `incidents` (revisa Fernando)

- Ficheros: `incidents/IncidentSearchOrder.java` (nuevo), `IncidentService.searchForStaff(criteria, order, after, limit)` (el método de tres argumentos queda como `PRIORITY`), `domain/IncidentRepository.java` (`findStaffCandidatesNewest` y `findStaffCandidatesOldest`).
- Test: `StaffSearchOrderIntegrationTest` (Testcontainers): orden y recorrido por páginas en `NEWEST` y `OLDEST` (criterios 1 y 2).
- Verificar: `./mvnw -Dtest=StaffSearchOrderIntegrationTest test`.

### 2. Orden y páginas llenas en `search`

- Ficheros: `search/StaffInboxOrder.java` (nuevo), `StaffIncidentInboxService` (orden, token con orden y lotes), `web/StaffIncidentInboxQuery` (`order`), `web/StaffIncidentInboxController`.
- Tests: `StaffIncidentInboxServiceTest` (criterios 3, 5, 6 y 7; el test que esperaba una página vacía con token pasa a esperar la página rellenada, porque es el cambio que pide V1-07), `StaffIncidentInboxIntegrationTest` (criterios 1 y 4).
- Contrato: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- Verificar: `./mvnw -Dtest='StaffIncidentInbox*' test`.

### 3. Selector en la bandeja

- Ficheros: `frontend/src/features/search/inbox/` (`inboxApi.ts`, `inboxQuery.ts`, `InboxPage.tsx`).
- Test: `InboxPage.test.tsx` (criterio 8).
- Verificar: `cd frontend && npm test`.

### 4. Documentación

- `CHANGELOG.md`.

## Verificación final

- [ ] `./mvnw -B verify` y `cd frontend && npm ci && npm run lint && npm run build && npm test` en verde (CI)
- [ ] Cada criterio con su test
- [ ] `OpenApiContractTest` con el contrato regenerado

## ¿Qué haría fallar esto?

- Cortar la página a mitad de un lote y devolver el cursor del último leído → se saltarían incidencias; el test del criterio 5 comprueba que sigue tras la última devuelta.
- Un token de prioridad usado con `NEWEST` → lo rechaza el criterio 3.

## Riesgos y notas

- Toca `incidents` (Fernando): declarado aquí para su revisión.
