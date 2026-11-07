# Plan · 009 · Gestión de duplicados desde la bandeja del operador

Spec: [spec.md](spec.md)

## Pasos

### 1. Añadir el cliente tipado para candidatos duplicados

- Ficheros: `frontend/src/features/search/inbox/inboxApi.ts`, `frontend/src/features/search/inbox/InboxPage.test.tsx`.
- Añadir consulta paginada de candidatos y acciones de confirmación y rechazo usando los tipos generados desde OpenAPI.
- Test que lo demuestra: las pruebas de la bandeja comprueban las rutas, los parámetros de paginación, el cuerpo de decisión y la propagación de errores.
- Verificar: `cd frontend; npm test -- src/features/search/inbox/InboxPage.test.tsx`
- [x] Hecho

### 2. Mostrar candidatos bajo demanda en las incidencias de la bandeja

- Ficheros: `frontend/src/features/search/inbox/InboxPage.tsx`, `frontend/src/features/search/inbox/DuplicateCandidates.tsx`, `frontend/src/features/search/inbox/inbox.css`, `frontend/src/features/search/inbox/InboxPage.test.tsx`.
- Añadir una sección desplegable por incidencia solo para `OPERATOR`; cargar candidatos al abrirla, mostrar la incidencia relacionada y la similitud, y permitir avanzar por páginas.
- Test que lo demuestra: carga bajo demanda, lista vacía, paginación, estados de carga y error con reintento; técnico, administrador y ciudadano no consultan candidatos.
- Verificar: `cd frontend; npm test -- src/features/search/inbox/InboxPage.test.tsx`
- [x] Hecho

### 3. Conectar las acciones de confirmar y rechazar

- Ficheros: `frontend/src/features/search/inbox/DuplicateCandidates.tsx`, `frontend/src/features/search/inbox/InboxPage.test.tsx`, `CHANGELOG.md`.
- Añadir ambas acciones para cada candidato pendiente; al completar una acción, reflejar el estado devuelto por la API y quitarlo de la lista pendiente. Mostrar errores y permitir reintentar sin presentar éxito falso.
- Test que lo demuestra: confirmación y rechazo invocan la ruta correcta, actualizan la interfaz solo tras éxito y muestran los errores de decisión.
- Verificar: `cd frontend; npm test -- src/features/search/inbox/InboxPage.test.tsx`
- [x] Hecho

## Verificación final

- [x] `cd frontend; npm run lint` — pasa; quedan dos avisos existentes en `useCatalog.ts` y `AuditLogPage.tsx`.
- [x] `cd frontend; npm run build` — pasa; Vite muestra el aviso existente de chunk mayor de 500 kB.
- [ ] `cd frontend; npm test` — varias ejecuciones paralelas locales fallaron de forma intermitente en pruebas existentes distintas; los mismos archivos pasan aislados y la suite completa pasa con un worker.
- [x] `cd frontend; npm test -- --maxWorkers=1` — 46 archivos y 431 tests pasan.
- [x] `cd frontend; npm test -- src/features/search/inbox/InboxPage.test.tsx` — 23 tests pasan.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `InboxPage.test.tsx`: carga bajo demanda y paginación.
  - Criterio 2 → `InboxPage.test.tsx`: estado vacío.
  - Criterio 3 → `InboxPage.test.tsx`: confirmación.
  - Criterio 4 → `InboxPage.test.tsx`: rechazo.
  - Criterio 5 → `InboxPage.test.tsx`: errores y reintentos.
  - Criterio 6 → `InboxPage.test.tsx`: roles sin acceso.
- [x] No cambia `docs/api/openapi.json`: se reutiliza el contrato existente.
- [x] No cambia `workspace.dsl` ni ADR: no cambia la arquitectura.

## ¿Qué haría fallar esto?

- La lista o las acciones apuntan a rutas incorrectas → MSW verifica métodos, rutas, parámetros y cuerpos.
- Un rol distinto de `OPERATOR` consume accidentalmente endpoints protegidos → tests de rol en `InboxPage.test.tsx`.
- Una acción fallida se presenta como completada → tests de error de las acciones en `InboxPage.test.tsx`.

## Riesgos y notas

- La consulta automática solo devuelve candidatos cuyo `duplicateIncidentId` coincide con la incidencia consultada, según la spec `search/006`.
- Rechazar actualiza el estado a `REJECTED`; no se implementa borrado físico ni fusión de incidencias.
