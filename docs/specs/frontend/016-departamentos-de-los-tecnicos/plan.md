# Plan · 016 · Departamentos de los técnicos en la aplicación

Spec: [spec.md](spec.md) · Backend: [identity/011](../../identity/011-departamentos-del-tecnico/plan.md), que va antes en la misma PR.

## Pasos

### 1. Tipos y llamadas a la API

- Ficheros:
  - `src/api/generated/api.d.ts`, regenerado con `npm run generate:api` a partir de la instantánea del paso 7 del backend.
  - `features/identity/admin/adminApi.ts`: `fetchTechnicians(pageToken)` y `saveTechnicianDepartments(id, departmentIds)` con `apiFetch` y los tipos generados.
  - `features/identity/admin/adminMessages.ts`: los textos de `USER_NOT_FOUND`, `USER_NOT_TECHNICIAN` e `INVALID_DEPARTMENT` en esta pantalla.
  - Los datos de prueba de MSW que simulan `/users/me` ganan `departments` donde haga falta.
- Test que lo demuestra: `npm run build` (los tipos compilan) y los tests existentes en verde con el `departments` nuevo.
- Verificar: `cd frontend && npm run lint && npm run build && npx vitest run src/features/identity src/session`
- [x] Hecho

### 2. Departamentos en el perfil (criterios 1 y 2)

- Ficheros: `features/identity/ProfilePage.tsx`, con la fila "Departamentos" solo para `TECHNICIAN`, o "Sin departamento". El tipo del usuario de la sesión gana `departments` (`session/`).
- Test que lo demuestra: `ProfilePage.test.tsx`: técnico con dos departamentos, técnico sin departamentos y operador sin la fila.
- Verificar: `npx vitest run src/features/identity/ProfilePage.test.tsx`
- [x] Hecho

### 3. Pantalla de técnicos: lista y formulario (criterios 3 a 7 y 9)

- Ficheros:
  - `features/identity/admin/TechniciansPage.tsx`: lista con "Cargar más" y error con "Reintentar". Reutiliza `CatalogPageState` para la carga y el error.
  - `features/identity/admin/TechnicianDepartmentsForm.tsx`: casillas con los departamentos activos, guardar y cancelar, y los errores junto al formulario.
  - `features/identity/admin/admin.css`: lo mínimo para la lista y las casillas, con los tokens de la base (tema claro y oscuro).
  - `features/identity/admin/technicianTestApi.ts`: la API simulada con estado para los tests, como `catalogTestApi.ts`.
- Test que lo demuestra: `TechniciansPage.test.tsx`:
  - la lista con departamentos y "Sin departamento", y "Cargar más" con `pageToken` (criterio 3);
  - el formulario con los activos marcados (criterio 4);
  - guardar, con y sin departamentos, y el aviso (criterio 5);
  - 422 `INVALID_DEPARTMENT` conservando lo marcado, y 404 o 422 `USER_NOT_TECHNICIAN` recargando la lista (criterio 6);
  - error de carga con "Reintentar" (criterio 7).
- Verificar: `npx vitest run src/features/identity/admin`
- Nota de la build: la ruta de `app/access.ts` y `app/routes.tsx` entra en este paso, porque los tests abren la pantalla con `renderApp`. El paso 4 se queda con el acceso desde `/admin` y los tests de navegación.
- [x] Hecho

### 4. Ruta y acceso desde administración (criterios 3, 7 y 8)

- Ficheros: `app/access.ts` (`/admin/technicians`, solo `ADMIN`, dueño P1), `app/routes.tsx` y `features/identity/admin/AdminHomePage.tsx` (acceso a "Técnicos").
- Test que lo demuestra:
  - `AdminHomePage.test.tsx`: el acceso nuevo, y que un 401 al cargar "Técnicos" cierra la sesión;
  - `navigation.test.tsx`: `CITIZEN`, `OPERATOR` y `TECHNICIAN` vuelven a su inicio desde `/admin/technicians`.
- Verificar: `npx vitest run src/app src/features/identity/admin`
- [x] Hecho

### 5. Cierre y prueba manual (criterio 10)

- Ficheros: `frontend/README.md` (la ruta nueva), la tabla de rutas de la spec `frontend/001`, y las specs `identity/011` y `frontend/016` a `implementada`.
- Prueba manual: con el backend real y Chromium a 360 px, el `ADMIN` cambia los departamentos de un técnico y ese técnico los ve en su perfil. Sin desplazamiento horizontal, con botones de al menos 48 px, en tema claro y oscuro.
- Verificar: `cd frontend && npm ci && npm run lint && npm run build && npm test`, y `./mvnw -B verify`.
- Prueba manual (2026-12-03, Chromium a 360 px, perfil `dev`): el `ADMIN` añade Movilidad a `tecnico3@urbanpulse.dev` desde Administración → Técnicos, y ese técnico ve "Alumbrado público, Movilidad" en su perfil. Sin desplazamiento horizontal y con todos los botones y casillas de al menos 48 px de alto, en tema claro y oscuro.
- [x] Hecho

### 6. Partir de los departamentos actuales al abrir el formulario (criterios 4, 6 y 7; revisión de la PR #280)

- Motivo: Fernando detectó que las casillas salían de la fila cargada al entrar. Un departamento reactivado o añadido por otro `ADMIN` después aparecía desmarcado y se borraba al guardar.
- Ficheros:
  - backend: `GET /api/v1/users/{id}/departments` (criterio 17 de `identity/011`);
  - `adminApi.ts`: `fetchTechnicianDepartments`;
  - `TechnicianDepartmentsForm.tsx`: al abrirse pide los activos y los del técnico, parte de ellos y actualiza la fila; mientras cargan no deja guardar; los errores de carga, con "Reintentar"; 404 y 422 `USER_NOT_TECHNICIAN` recargan la lista;
  - `TechniciansPage.tsx`: deja de pedir los departamentos al entrar;
  - `technicianTestApi.ts`: el `GET` simulado.
- Test que lo demuestra: `TechniciansPage.test.tsx`, con el recorrido de Fernando (departamento reactivado y departamento añadido por otro `ADMIN`), que estaba en rojo antes del arreglo; el 404 al abrir; y los errores de carga en el formulario.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`
- [x] Hecho

## Verificación final

- [x] `npm run lint`, `npm run build` y `npm test` en verde: `Test Files 52 passed (52)`, `Tests 536 passed (536)`. Backend: `./mvnw -B verify` con `Tests run: 1631, Failures: 0, Errors: 0, Skipped: 0`.
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 y 2 → `ProfilePage.test.tsx`
  - Criterios 3 a 7 → `TechniciansPage.test.tsx`, `AdminHomePage.test.tsx`
  - Criterio 8 → `navigation.test.tsx`
  - Criterio 9 → los tests de pantalla, y la prueba manual en tema claro y oscuro
  - Criterio 10 → prueba manual

## ¿Qué haría fallar esto?

- Algún test existente simula `/users/me` sin `departments` y el perfil del técnico falla → se ve en el paso 1 y se ajusta el dato de prueba.
- Una PR de otro, que toque `app/access.ts` o `routes.tsx` a la vez, da conflicto → se resuelve dejando las dos rutas.

## Riesgos y notas

- La PR #275 (Juanjo) y la #276 (Fernando) tocan el frontend, pero no las mismas carpetas. Si entran antes, se trae `develop` y se vuelve a ejecutar la suite.
