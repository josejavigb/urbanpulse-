# Plan · 020 · Equipos de técnicos en administración

Spec: [spec.md](spec.md) · Backend: [identity/014](../../identity/014-equipos-de-tecnicos/plan.md), que va antes en la misma PR (sus pasos 10 y 12 dejan la instantánea `docs/api/openapi.json`).

Todo está en `frontend/src/` (las rutas de abajo son relativas a esa carpeta), dentro de `features/identity/admin/` salvo la ruta. No cambia componentes comunes (`CatalogItem`, `CatalogForm`, `useCatalog`, `LoadState`); si al escribirlo hiciera falta, se para y se declara aquí para que lo revise Ignacio. En cada paso se escribe primero el test (rojo) y después el código mínimo.

## Pasos

### 1. Tipos y llamadas a la API

- Ficheros:
  - `api/generated/api.d.ts`, regenerado con `npm run generate:api` a partir de la instantánea del backend.
  - `features/identity/admin/adminApi.ts`, con `apiFetch` y los tipos generados: `listDepartmentTeams(departmentId, signal)` (siempre con `includeInactive=true`), `fetchTeam(id, signal)`, `createTeam(departmentId, name)`, `renameTeam(id, name)`, `setTeamActive(id, active)` (`:deactivate` o `:activate`), `saveTeamMembers(id, memberIds)` y `fetchDepartmentTechnicians(departmentId, signal)`.
  - `test/server.ts`: los usuarios de ejemplo ganan `teamIds: []`. Con los tipos regenerados, `User` (`Required<UserResponse>`, `session/context.ts`) exige el campo nuevo de `/users/me` (spec `identity/014`, decisión 11) y sin él los tests no compilan. Solo el dato vacío: usarlo para el botón "Empezar" es de la #317 (`lifecycle/015`).
  - `features/identity/admin/teamTestApi.ts`: la API simulada con estado para MSW (departamentos, equipos, técnicos por departamento y los errores de la spec), como `technicianTestApi.ts`.
- Test que lo demuestra (primero): `npm run build` (los tipos compilan con las llamadas nuevas y con `teamIds` en los usuarios de ejemplo) y los tests existentes en verde con los tipos regenerados.
- Verificar: `cd frontend && npm run generate:api && npm run lint && npm run build && npx vitest run src/features/identity`
- [x] Hecho

### 2. Textos de la auditoría (criterio 14)

- Ficheros: `features/identity/admin/adminMessages.ts`: "Equipo creado", "Equipo renombrado", "Equipo dado de baja", "Equipo reactivado" y "Miembros del equipo cambiados" para `TEAM_CREATED`, `TEAM_UPDATED`, `TEAM_DEACTIVATED`, `TEAM_ACTIVATED` y `TEAM_MEMBERS_CHANGED`, y "Equipo" para el recurso `TEAM` en `resourceTypes`.
- Test que lo demuestra (primero): `features/identity/admin/AuditLogPage.test.tsx`: entradas simuladas con las cinco acciones y el recurso `TEAM` muestran esos textos; y al elegir "Equipo" en el filtro "Tipo de recurso" y filtrar, la petición lleva `resourceType=TEAM`.
- Verificar: `npx vitest run src/features/identity/admin/AuditLogPage.test.tsx`
- [x] Hecho

### 3. Pantalla: departamento y lista de equipos (criterios 3, 4, 5 y 12)

- Ficheros:
  - `features/identity/admin/TeamsPage.tsx`: departamentos con `listCatalog<Department>('departments')`, solo los activos por nombre, en un desplegable "Departamento" con el primero elegido; los equipos del elegido con `listDepartmentTeams`, cada uno con nombre, "Activo" o "Inactivo" en texto y sus miembros por nombre, o "Sin miembros"; "Este departamento no tiene equipos"; aviso sin desplegable si no hay departamentos activos. La respuesta de un departamento anterior se descarta con `AbortController` y comprobando el departamento elegido al llegar. Carga y error con `LoadState`; si falla una recarga, se conserva la lista anterior con el error y "Reintentar". 401 cierra la sesión, como en las demás pantallas.
  - `app/access.ts` (`/admin/teams`, solo `ADMIN`, dueño P1) y `app/routes.tsx`: entran en este paso porque los tests abren la pantalla con `renderApp`, como en `frontend/016`.
  - `features/identity/admin/admin.css`: solo si hace falta alguna clase para la fila del equipo, con los tokens de la base.
- Test que lo demuestra (primero): `features/identity/admin/TeamsPage.test.tsx`:
  - la lista con activos e inactivos, miembros y "Sin miembros", y la petición con `includeInactive=true` (criterio 3);
  - el departamento sin equipos y sin departamentos activos (criterios 3 y 5);
  - cambiar de departamento con la respuesta anterior retrasada (`delay` de MSW): solo se ven los equipos del elegido (criterio 4);
  - error 5xx y de red con "Reintentar", sin datos a medias, y 401 que cierra la sesión (criterio 12).
- Verificar: `npx vitest run src/features/identity/admin/TeamsPage.test.tsx`
- [x] Hecho

### 4. Crear y renombrar (criterios 6 y 7)

- Ficheros: `features/identity/admin/TeamsPage.tsx` (formulario "Crear equipo" y "Renombrar" en cada fila), con el mismo marcado y las clases de `CatalogForm` y `CatalogItem` sin cambiarlos; si se pueden usar tal cual, se usan. Los textos de error en `adminMessages.ts` ("Ya hay un equipo con ese nombre en este departamento.").
- Test que lo demuestra (primero): `TeamsPage.test.tsx`:
  - crear: `POST /departments/{id}/teams`, la lista se vuelve a pedir y sale el aviso; 409 `TEAM_NAME_TAKEN` junto al campo conservando lo escrito; nombre vacío sin petición (criterio 6);
  - renombrar: `PATCH /teams/{id}` solo con `name`; los mismos errores; sin cambios, ninguna petición (criterio 7).
- Verificar: `npx vitest run src/features/identity/admin/TeamsPage.test.tsx`
- [x] Hecho

### 5. Baja y reactivación (criterio 8)

- Ficheros: `TeamsPage.tsx`: "Dar de baja" con confirmación y "Reactivar" sin ella, como `CatalogItem`. El 422 `INVALID_DEPARTMENT` al reactivar se muestra junto al equipo ("No se puede reactivar: su departamento está de baja.", en `adminMessages.ts`).
- Test que lo demuestra (primero): `TeamsPage.test.tsx`: confirmar la baja envía `:deactivate` y la fila pasa a "Inactivo" con sus miembros; cancelar no envía nada; "Reactivar" envía `:activate` sin confirmar; el 422 se muestra en la fila.
- Verificar: `npx vitest run src/features/identity/admin/TeamsPage.test.tsx`
- [x] Hecho

### 6. Formulario de miembros (criterios 9, 10, 11 y 12)

- Ficheros:
  - `features/identity/admin/TeamMembersForm.tsx` (nuevo, como `TechnicianDepartmentsForm.tsx`): al abrirlo pide a la vez `fetchTeam` y `fetchDepartmentTechnicians`; una casilla por técnico (`up-admin__checks`), marcadas según el equipo recibido y no según la fila; guardar desactivado mientras carga; si falla la carga, error y "Reintentar" en el formulario, sin poder guardar. Guardar envía `saveTeamMembers` con los ids marcados (también vacío), y la fila muestra los miembros de la respuesta.
  - `adminMessages.ts`: "Algún técnico ya no es de este departamento." (`INVALID_TEAM_MEMBER`) y los textos de `INVALID_DEPARTMENT` y `TEAM_NOT_FOUND` en este formulario.
  - `TeamsPage.tsx`: el botón "Cambiar miembros" de cada fila.
- Test que lo demuestra (primero): `TeamsPage.test.tsx` (o `TeamMembersForm.test.tsx` si crece mucho):
  - las dos peticiones al abrir y las casillas según `GET /teams/{id}` aunque la fila esté desfasada; guardar desactivado mientras cargan (criterio 9);
  - guardar con casillas cambiadas y con todas desmarcadas, la fila actualizada y el aviso (criterio 10);
  - 422 `INVALID_TEAM_MEMBER` conserva lo marcado y vuelve a pedir los técnicos; 422 `INVALID_DEPARTMENT` y 404 `TEAM_NOT_FOUND` muestran su mensaje y vuelven a pedir la lista (criterio 11);
  - error al cargar el formulario con "Reintentar" y sin poder guardar (criterio 12).
- Verificar: `npx vitest run src/features/identity/admin`
- [x] Hecho

### 7. Acceso desde administración (criterios 1 y 2)

- Ficheros: `features/identity/admin/AdminHomePage.tsx`: el acceso "Equipos" ("Los técnicos de cada departamento que trabajan juntos.") a `/admin/teams`.
- Test que lo demuestra (primero):
  - `features/identity/admin/AdminHomePage.test.tsx`: el acceso nuevo y su enlace (criterio 1);
  - `app/navigation.test.tsx`: `CITIZEN`, `OPERATOR`, `TECHNICIAN` y `AUDITOR` ven en `/admin/teams` el aviso "Acceso denegado" y vuelven a su inicio con "Ir a mi área", con el patrón de los demás tests de acceso denegado de ese fichero (criterio 2).
- Verificar: `npx vitest run src/app src/features/identity/admin`
- [x] Hecho

### 8. Cierre y prueba manual (criterios 13 y 15)

- Ficheros: `frontend/README.md` (la ruta nueva), la tabla de rutas de la spec `frontend/001` (`/admin/teams`, `ADMIN`, P1) y la spec a `estado: implementada`.
- Prueba manual (criterio 13): con el backend real (perfil `dev`) y Chromium a 360 px, en tema claro y oscuro: el `ADMIN` crea un equipo, le pone dos técnicos, lo renombra, lo da de baja y lo reactiva, y ve las cinco acciones en la auditoría. Sin desplazamiento horizontal y con botones y casillas de al menos 48 px. Se anota aquí la fecha y el resultado.
- Verificar: `cd frontend && npm ci && npm run lint && npm run build && npm test` (criterio 15). La suite completa del backend la hace el CI al hacer push.
- Resultado de la prueba a 360 px (2026-12-10, automatizada con Playwright y Chromium fuera del repositorio, backend real con el perfil `dev` en una base de datos propia; departamento «Alumbrado público»). En cada paso se comprueba que no hay desplazamiento horizontal (ancho del documento 360/360), que todos los botones, desplegables, campos y casillas miden al menos 48 px de alto y que la consola no da errores:

  | Paso | Claro | Oscuro |
  |---|---|---|
  | Abre Equipos desde Administración | OK | OK |
  | Crea el equipo | OK | OK |
  | Le pone dos técnicos (Elena Romero Diaz y Tecnica de ejemplo) | OK | OK |
  | Lo renombra | OK | OK |
  | Lo da de baja (con confirmación) | OK | OK |
  | Lo reactiva | OK | OK |
  | Ve las cinco acciones en `/audit-logs?resourceType=TEAM&resourceId=<id>` | OK | OK |

- [x] Hecho

## Verificación final

- [x] `npm run lint`, `npm run build` y `npm test` en verde (2026-12-10): lint sin errores (7 avisos `set-state-in-effect`, el mismo patrón que `AuditLogPage` y `TechnicianDepartmentsForm`), build `built in 1.01s` y `Test Files 63 passed (63)`, `Tests 744 passed (744)`
- [x] Cada criterio de aceptación tiene su test (comprobado con `spec-verifier`):
  - Criterio 1 → `AdminHomePage.test.tsx`
  - Criterio 2 → `navigation.test.tsx`
  - Criterios 3 a 5 → `TeamsPage.test.tsx`
  - Criterios 6 y 7 → `TeamsPage.test.tsx`
  - Criterio 8 → `TeamsPage.test.tsx`
  - Criterios 9 a 11 → `TeamsPage.test.tsx` (o `TeamMembersForm.test.tsx`)
  - Criterio 12 → `TeamsPage.test.tsx`
  - Criterio 13 → prueba manual del paso 8
  - Criterio 14 → `AuditLogPage.test.tsx`
  - Criterio 15 → `npm run lint && npm run build && npm test`
- [x] Tipos regenerados de `docs/api/openapi.json` (se generan en `prebuild` y `pretest`)

## ¿Qué haría fallar esto?

- La instantánea del backend cambia después de generar los tipos → `npm run build` falla o los tipos no coinciden. Se regeneran en el paso 1 y otra vez antes del push si cambia `docs/api/openapi.json`.
- Una respuesta lenta de otro departamento pisa la lista → lo cubre el test con `delay` del paso 3.
- Repetir el marcado de `CatalogItem` en vez de usarlo → duplicación. Se intenta usar tal cual; si no encaja sin cambiarlo, se para y se pregunta a Ignacio antes de tocar componentes comunes.
- La #320 ya está en `develop` con el aviso de acceso denegado de `frontend/019`: si otra PR cambia el guardia de rutas, falla el test del criterio 2.

## Riesgos y notas

- Depende solo del backend de esta misma PR (`identity/014`), no de la #317.
- La prueba manual necesita el backend con el perfil `dev` y los equipos de ejemplo del paso 11 del plan de `identity/014`.
