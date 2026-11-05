# Plan · 008 · Pantallas del administrador

Spec: [spec.md](spec.md)

Se construye sobre `develop` con la PR #159 (spec `frontend/007`) ya fusionada, porque el menú del `ADMIN` usa su navegación (`isNavigationAvailable` y el menú de 5 entradas).

## Pasos

### 1. Backend: nombre del actor en la auditoría (criterio 13)

- Ficheros:
  - `identity/audit/AuditLogQueryService.java`: `actorNames(Collection<Long> actorIds)` devuelve el nombre de cada id que existe, con una sola consulta a `UserRepository` (mismo módulo);
  - `identity/web/AuditLogEntryResponse.java`: gana `actorName`;
  - `identity/web/AuditLogController.java`: rellena `actorName` con los nombres de la página;
  - `docs/api/openapi.json`, regenerado.
- Test que lo demuestra:
  - `AuditLogQueryIntegrationTest`: un actor que existe trae su nombre; un id inexistente y un actor nulo, ninguno; y una página solo con acciones del sistema responde 200 sin nombres (regresión: daba 500 por `Map.of().get(null)`, lo encontró la revisión con `spec-verifier`);
  - `AuditLogQueryServiceTest`: los nombres de una página se leen en una sola consulta, sin ids repetidos ni nulos, y sin consulta si no hay ningún actor;
  - `AuditLogControllerTest`: la respuesta lleva `actorName`.
- Verificar: `./mvnw -Dtest='AuditLog*Test' test` y `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.
- [x] Hecho: 23 tests de auditoría en verde; el contrato solo gana `actorName`

### 2. Rutas, menú e inicio del `ADMIN` (criterios 1 y 2)

- Ficheros:
  - `app/access.ts`: rutas `/admin`, `/admin/departments`, `/admin/categories` y `/admin/audit-logs` (solo `ADMIN`, dueño P1); `homeOf('ADMIN')` pasa a `/admin`;
  - `app/BottomNav.tsx`: menú del `ADMIN` (Administración, Bandeja, Mapa, Avisos y Perfil);
  - `app/routes.tsx` y `features/identity/admin/AdminHomePage.tsx`, con accesos a las tres pantallas;
  - la nueva ruta en la tabla de la spec `frontend/001`.
- Test que lo demuestra: `navigation.test.tsx` (menú e inicio de cada rol, y redirección de `CITIZEN`, `OPERATOR` y `TECHNICIAN` desde `/admin…`) y `AdminHomePage.test.tsx` (accesos a las tres pantallas).
- Verificar: `npx vitest run src/app src/features/identity/admin`.
- [x] Hecho: tres tests existentes esperaban que el `ADMIN` empezara en `/inbox` (`navigation`, `LoginPage` y `MyIncidentsPage`); se ajustan al inicio nuevo de la spec

### 3. Departamentos (criterios 3 a 6 y 15)

- Ficheros: `features/identity/admin/DepartmentsPage.tsx`, `adminApi.ts` (llamadas con `apiFetch` y los tipos generados), `adminMessages.ts` (textos de los `code`) y `admin.css`.
  - Comparten con Categorías: `CatalogForm.tsx` (alta y edición), `CatalogItem.tsx` (fila con sus acciones), `useCatalog.ts`, `CatalogPageState.tsx` (carga y error) y `catalogText.ts` (textos en masculino y femenino). En los tests, `catalogTestApi.ts` simula la API con estado.
- Test que lo demuestra: `DepartmentsPage.test.tsx`, con MSW: lista con activos e inactivos, crear, renombrar, 409 `DEPARTMENT_NAME_TAKEN` conservando lo escrito, dar de baja con confirmación, 409 `DEPARTMENT_IN_USE`, reactivar sin confirmación, y error de carga con "Reintentar".
- Verificar: `npx vitest run src/features/identity/admin`.
- [x] Hecho

### 4. Categorías (criterios 7 a 9 y 15)

- Ficheros: `features/identity/admin/CategoriesPage.tsx` y lo que haga falta en `adminApi.ts` y `adminMessages.ts`.
- Test que lo demuestra: `CategoriesPage.test.tsx`: lista con el nombre del departamento, desplegable solo con departamentos activos, crear, 409 `CATEGORY_NAME_TAKEN`, 422 `INVALID_DEPARTMENT`, cambiar nombre y departamento, dar de baja y reactivar.
- Verificar: `npx vitest run src/features/identity/admin`.
- [x] Hecho: al editar, el desplegable ofrece también el departamento actual aunque esté inactivo, marcado "(inactivo)", para que se vea cuál tiene

### 5. Auditoría (criterios 10 a 12 y 15)

- Ficheros: `features/identity/admin/AuditLogPage.tsx` y las acciones en texto en `adminMessages.ts`.
- Test que lo demuestra: `AuditLogPage.test.tsx`:
  - entradas con la acción en texto (y el código si no se conoce), el recurso con enlace si es una incidencia, el nombre, "Tú" y "Sistema";
  - "Cargar más" con `pageToken`;
  - "Ver solo sus acciones" con `actorId` y "Quitar";
  - filtros con `resourceType`, `resourceId`, `from` y `to` en la hora de España, y "desde" posterior a "hasta" sin llamar a la API;
  - vacío y error.
- Verificar: `npx vitest run src/features/identity/admin`.
- [x] Hecho: los días se pasan a instantes con `auditDates.ts` (con su test, también en el cambio de hora)

### 6. Cierre

- Ficheros: `CHANGELOG.md`, `frontend/README.md` (rutas), README (el administrador en "Características"), la spec a `implementada`.
- Prueba manual (criterio 14): las tres pantallas a 360 px con el backend real y el usuario `admin@urbanpulse.dev`, con capturas.
- Verificar: `./mvnw -B verify` y `cd frontend && npm run lint && npm run build && npm test`.
- [x] Hecho: la prueba manual encontró que la cabecera común partía "Departamentos" a mitad de palabra a 360 px (`overflow-wrap: anywhere`). Se corrige en `ui/ui.css`: solo parte una palabra que no cabe sola y baja el título a 19 px hasta 389 px. Todos los títulos caben en una línea a 320, 360 y 390 px

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1428, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [x] `npm run lint`, `npm run build` y `npm test` en verde: 46 ficheros y 414 tests
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 y 2 → `navigation.test.tsx`, `AdminHomePage.test.tsx`
  - Criterios 3 a 6 → `DepartmentsPage.test.tsx`
  - Criterios 7 a 9 → `CategoriesPage.test.tsx`
  - Criterios 10 a 12 → `AuditLogPage.test.tsx`
  - Criterio 13 → `AuditLogQueryIntegrationTest`, `AuditLogQueryServiceTest`, `AuditLogControllerTest`
  - Criterio 14 → prueba manual con el backend real y Chromium a 360 px: el `ADMIN` entra en `/admin`; en las cuatro pantallas no hay desplazamiento horizontal (`scrollWidth` 360) ni botones de menos de 48 px; un departamento creado sale en la auditoría como "Departamento creado · Tú"
  - Criterio 15 → un test de error de carga con "Reintentar" en cada pantalla, y `AdminHomePage.test.tsx` (un 401 al cargar cualquiera de las tres cierra la sesión)
- [x] `docs/api/openapi.json` regenerado: solo añade `actorName`

## ¿Qué haría fallar esto?

- Que la PR #159 no esté fusionada al empezar el paso 2 → el menú se apoya en su `BottomNav`. Si no ha entrado, el paso 2 espera o se rehace sobre la navegación actual.
- Que otra PR cambie `openapi.json` a la vez → conflicto en el contrato. Se resuelve regenerando (`docs/api/README.md`).
- Que el cambio de inicio del `ADMIN` rompa tests que esperan `/inbox` → se ven en `npm test` del paso 2 y se actualizan, porque es el comportamiento nuevo que pide la spec.

## Riesgos y notas

- Calendario: todo esta noche para la entrega de mañana. Si no da tiempo, lo que esté hecho se queda en la rama y entra en la siguiente entrega. No se fusiona a medias.
