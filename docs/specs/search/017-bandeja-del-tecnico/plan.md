# Plan · 017 · La bandeja del técnico

Spec: [spec.md](spec.md) · Issue: #428

## Pasos

### 1. Ámbito en el servicio

- Ficheros: `search/StaffIncidentInboxService.java` (departamentos del ámbito e ids asignados).
- Tests: `StaffIncidentInboxServiceTest` (criterios 1 a 4) y `StaffIncidentInboxIntegrationTest` (dos técnicos de departamentos distintos, de punta a punta).
- Verificar: `./mvnw -Dtest='StaffIncidentInbox*' test`.

### 2. Web

- Ficheros: `frontend/src/features/search/inbox/InboxPage.tsx` (departamentos del técnico y mensaje de 403).
- Test: `InboxPage.test.tsx` (criterio 5).
- Verificar: `cd frontend && npx vitest run src/features/search/inbox`.

### 3. Documentación

- Nota en la spec `search/007` y `CHANGELOG.md`.
