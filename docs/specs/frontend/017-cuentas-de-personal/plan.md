# Plan · 017 · Cuentas de personal en la aplicación

Spec: [spec.md](spec.md) · Backend: [identity/012](../../identity/012-cuentas-de-personal/plan.md), que va antes en la misma PR.

## Pasos

### 1. Tipos y llamadas a la API

- Ficheros:
  - `src/api/generated/api.d.ts`, regenerado con `npm run generate:api` a partir de la instantánea del paso 4 del backend.
  - `features/identity/admin/adminApi.ts`:
    - `StaffUser` (del esquema `StaffUserResponse`);
    - `Technician` pasa a ser un `StaffUser`, así que la pantalla de técnicos no cambia;
    - `fetchStaff(pageToken)` y `createStaffUser(values)`, con `apiFetch`.
  - `features/identity/admin/adminMessages.ts`: los textos del alta (`EMAIL_ALREADY_REGISTERED` junto al correo, `INVALID_DEPARTMENT` junto a las casillas) y `auditActions.USER_CREATED`.
- Test que lo demuestra: `npm run build` (los tipos compilan) y los tests de Técnicos y de la auditoría siguen en verde.
- Verificar: `cd frontend && npm run lint && npm run build && npx vitest run src/features/identity`
- [x] Hecho

### 2. Pantalla de cuentas de personal: lista y alta (criterios 1 a 8 y 10)

- Ficheros:
  - `features/identity/admin/StaffPage.tsx`: la lista con "Cargar más" y el error con "Reintentar", como Técnicos (`LoadState`); el aviso tras crear; y la recarga de la lista.
  - `features/identity/admin/StaffAccountForm.tsx`:
    - campos: nombre, correo y contraseña inicial (`TextField`, la contraseña con `type="password"` y `autocomplete="new-password"`), y rol (`SelectField`, Operador o Técnico);
    - con Técnico, las casillas de los departamentos activos, que se piden al abrir la pantalla;
    - la validación en el cliente y los errores de la API junto a su campo, con `errors[]` como en el registro (spec `frontend/001`).
  - `features/identity/admin/admin.css`: solo si hace falta. Las casillas reutilizan `up-admin__checks` y `up-admin__check` de Técnicos.
  - `features/identity/admin/staffTestApi.ts`: la API simulada con estado para los tests, como `technicianTestApi.ts`.
- Test que lo demuestra: `StaffPage.test.tsx`:
  - la lista con el rol en texto, departamentos o "Sin departamento" en los técnicos, y "Cargar más" con `pageToken` (criterio 1);
  - el error de carga de la lista o de los departamentos con "Reintentar" (criterio 2);
  - las casillas solo con Técnico, y nada marcado que se envíe con Operador (criterio 3);
  - crear un técnico con departamentos y un operador: el cuerpo enviado, el aviso, el formulario vacío y la cuenta nueva la primera (criterio 4);
  - los campos vacíos o no válidos sin llamar a la API (criterio 5);
  - 409 junto al correo y 422 `VALIDATION_ERROR` repartido por `errors[]`, conservando lo escrito (criterio 6);
  - 422 `INVALID_DEPARTMENT`: el error junto a las casillas, los activos se vuelven a pedir y el siguiente envío ya no lleva el dado de baja (criterio 7);
  - error de red o 5xx al crear, conservando lo escrito (criterio 8).
- Verificar: `npx vitest run src/features/identity/admin`
- Nota de la build: la ruta de `app/access.ts` y `app/routes.tsx` entra en este paso, porque los tests abren la pantalla con `renderApp`. El paso 3 se queda con el acceso desde `/admin` y los tests de navegación.
- [x] Hecho

### 3. Ruta y acceso desde administración (criterios 1, 2 y 9)

- Ficheros: `app/access.ts` (`/admin/staff`, solo `ADMIN`, dueño P1), `app/routes.tsx` y `features/identity/admin/AdminHomePage.tsx` (el acceso a "Cuentas de personal").
- Test que lo demuestra:
  - `AdminHomePage.test.tsx`: el acceso nuevo, y que un 401 al cargar "Cuentas de personal" cierra la sesión;
  - `navigation.test.tsx`: `CITIZEN`, `OPERATOR` y `TECHNICIAN` vuelven a su inicio desde `/admin/staff`.
- Nota: si los tests del paso 2 necesitan abrir la pantalla con `renderApp`, la ruta entra en el paso 2, como en `frontend/016`.
- Verificar: `npx vitest run src/app src/features/identity/admin`
- [x] Hecho

### 4. Cierre y prueba manual (criterios 10 y 11)

- Ficheros: `frontend/README.md` (la ruta nueva), la tabla de rutas de la spec `frontend/001`, y las specs `identity/012` y `frontend/017` a `implementada`.
- Prueba manual: con el backend real y Chromium a 360 px, en tema claro y oscuro:
  - el `ADMIN` crea un técnico con un departamento y un operador;
  - cada uno entra con su contraseña inicial y ve su rol en el perfil, y el técnico, su departamento;
  - el técnico aparece en Técnicos.

  Sin desplazamiento horizontal y con botones de al menos 48 px.
- Verificar: `cd frontend && npm ci && npm run lint && npm run build && npm test`, y `./mvnw -B verify`.
- Prueba manual (2026-12-05, Chromium a 360 px, perfil `dev`, tema claro y oscuro): el `ADMIN` crea desde Administración → Cuentas de personal un técnico de Movilidad y un operador. Salen los primeros de la lista, con su rol. Un correo repetido con otras mayúsculas da el error junto al correo. El técnico aparece en Técnicos. Cada uno entra con su contraseña inicial y ve en el perfil su rol, y el técnico, "Movilidad". Sin desplazamiento horizontal y con todos los botones, campos y casillas de al menos 48 px.
- Nota de la build: con un correo largo, la etiqueta del rol se salía de su tarjeta. Se arregla en `admin.css` (el bloque del nombre puede encogerse y el correo se parte donde haga falta), lo que también vale para las demás listas de administración.
- [x] Hecho

## Verificación final

- [x] `npm run lint`, `npm run build` y `npm test` en verde: `Test Files 53 passed (53)`, `Tests 554 passed (554)`. Backend: `./mvnw -B verify` con `Tests run: 1660, Failures: 0, Errors: 0, Skipped: 0`.
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 8 → `StaffPage.test.tsx`; el acceso del criterio 1 y el 401 del 2 → `AdminHomePage.test.tsx`
  - Criterio 9 → `navigation.test.tsx`
  - Criterios 10 y 11 → prueba manual (el 10 también lo cubren los tests de pantalla)

## ¿Qué haría fallar esto?

- El esquema `TechnicianResponse` desaparece al regenerar los tipos → el paso 1 lo sustituye por `StaffUser` antes de tocar nada más.
- Otra PR que toque `app/access.ts`, `routes.tsx` o `AdminHomePage.tsx` a la vez da conflicto → se resuelve dejando las dos rutas.
- `SelectField` no admite un valor vacío "Elige un rol" → se usa su `placeholder`, como el departamento de `CatalogForm`.
