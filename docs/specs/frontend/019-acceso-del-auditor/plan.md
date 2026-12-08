# Plan · frontend/019 · Acceso del auditor y avisos de acceso

Spec: [spec.md](spec.md) · Backend: [plan de `identity/013`](../../identity/013-rol-auditor/plan.md), en la misma PR · Issue: #207

Todo es de la base del frontend (P1). Los tests que comprueban la redirección silenciosa cambian; además de los de P1, cuatro casos de otros dueños (ver la nota del paso 2). Fuera de P1 solo cambian los roles de `/incidents/new` e `/incidents/:id` en `access.ts`, que es de P1.

## Pasos

### 1. El rol, sus textos, su inicio y su cabecera (criterios 1, 2 y 12) (45 min)

- Ficheros:
  - `src/lib/labels.ts`: `AUDITOR` en `Role` y "Auditor" en `roleLabels`.
  - `src/app/access.ts`: `AUDITOR` en `ALL_ROLES`; una lista para `/incidents/new` e `/incidents/:id` (`CITIZEN` y el personal operativo); `/audit-logs` para `AUDITOR` y `ADMIN`; `homeOf` con un caso por rol, sin caso por defecto.
  - `src/app/TopNav.tsx`: `itemsOf.AUDITOR` con "Auditoría".
  - `src/app/routes.tsx`: la pantalla de `/audit-logs` (de momento, la `AuditLogPage` actual).
  - `src/test/server.ts`: un usuario `AUDITOR` para `renderApp`.
- Test que lo demuestra (`app/navigation.test.tsx`):
  - el auditor empieza en `/audit-logs`, también desde "/" y desde una ruta que no existe;
  - su cabecera tiene "Auditoría", "Avisos" y "Perfil", y no "Nueva", "Bandeja", "Mapa" ni "Administración";
  - el perfil dice "Auditor";
  - el recorrido de todas las rutas con su primer rol sigue cubriendo cada una, y `homeOf` del test incluye `AUDITOR`.
- Verificar: `cd frontend && npx vitest run src/app/navigation.test.tsx && npm run build`
- Nota de la build: `homeOf` pasa a leer un `Record<Role, string>`, así que un rol sin inicio no compila. Las rutas de la incidencia usan la lista nueva `INCIDENT_ROLES` (`CITIZEN` y `STAFF`).
- [x] Hecho

### 2. Acceso denegado (criterios 7, 8 y 9) (45–60 min)

- Ficheros:
  - `src/app/AccessDenied.tsx` (nuevo): título "Acceso denegado", un texto que no nombra la ruta, el botón "Ir a mi área" (`homeOf`). Usa `Alert` y `Button` de `src/ui`, con el foco en el título.
  - `src/app/guards.tsx`: `RequireRole` muestra `AccessDenied` en lugar de redirigir. `AnonymousOnly` y `GoHome` no cambian.
- Test que lo demuestra:
  - `app/navigation.test.tsx`: un `CITIZEN` en `/inbox` y un `AUDITOR` en `/admin/staff` ven el aviso con su cabecera, la URL sigue siendo la pedida, "Ir a mi área" les lleva a su inicio y la sesión sigue abierta. Los casos que hoy comprueban la redirección (`/admin/*` desde otros roles, "una ruta que su rol no puede ver") pasan a comprobar el aviso.
  - `features/identity/LoginPage.test.tsx`: tras entrar con una cuenta que no puede ver la ruta pedida, va a su inicio, no al aviso (criterio 7). Ya existe: se comprueba que sigue en verde.
  - Accesibilidad: el título recibe el foco, el aviso está en una región `aria-live` y el botón mide al menos 48 px.
- Verificar: `cd frontend && npx vitest run src/app src/features/identity/LoginPage.test.tsx`
- Nota de la build: la suite entera encontró cuatro casos de otros dueños que esperaban la redirección (el riesgo de "¿Qué haría fallar esto?"), y no solo de P1, como decía este plan: `MyIncidentsPage.test.tsx` (P2, tres casos del criterio 7 de `frontend/005`) e `InboxPage.test.tsx` (P4, el ciudadano en la bandeja). Se adaptan al aviso sin quitar ninguna comprobación; los de `MyIncidentsPage` siguen llegando a su inicio, ahora con "Ir a mi área". Se declara en la spec y en la PR, con revisión de Fernando y Javi. `Page` gana `focusTitle` para llevar el foco al título del aviso.
- [x] Hecho

### 3. El registro en `/audit-logs`, con los filtros en la URL (criterios 3, 4 y 5) (60 min)

- Ficheros:
  - `src/features/identity/admin/AuditLogPage.tsx`:
    - los filtros aplicados en la URL (`useSearchParams`), con `replace` al aplicar;
    - la etiqueta "Solo lectura" para el auditor;
    - sin enlace al detalle de la incidencia para el auditor (la referencia en texto).
  - `src/app/access.ts` y `src/app/routes.tsx`: `/admin/audit-logs` lleva a `/audit-logs` conservando la query.
  - `src/features/identity/admin/AdminHomePage.tsx`: el acceso "Auditoría" apunta a `/audit-logs`.
- Test que lo demuestra:
  - `AuditLogPage.test.tsx`:
    - el auditor lo abre con su etiqueta y sin enlaces a incidencias; el `ADMIN` conserva el enlace;
    - con filtros aplicados, la URL los lleva y, al montar la página con esa URL, se pide a la API la misma consulta;
    - `/admin/audit-logs?…` lleva a `/audit-logs?…`.
  - `AdminHomePage.test.tsx`: el enlace nuevo.
- Verificar: `cd frontend && npx vitest run src/features/identity/admin`
- Nota de la build: la persona elegida con "Ver solo sus acciones" va en la URL solo con su id (`actorId`), sin su nombre: al abrir esa URL, el nombre se toma de las entradas que llegan. Para el auditor el registro es su inicio, así que no lleva botón atrás. La redirección de `/admin/audit-logs` está en `app/ToAuditLogs.tsx`. El aviso de lint `set-state-in-effect` de `AuditLogPage` ya existía (el efecto vacía la lista al cambiar la consulta).
- [x] Hecho

### 4. Sesión caducada (criterio 6) (30 min)

- Ficheros: ninguno de producción, si la vuelta ya funciona con los filtros en la URL. Si no, `guards.tsx`.
- Test que lo demuestra:
  - `AuditLogPage.test.tsx`: un auditor con filtros recibe un 401, va a "Entrar" con el aviso de sesión caducada y, al volver a entrar, regresa a `/audit-logs` con los mismos filtros y la API recibe la misma consulta;
  - `app/navigation.test.tsx`: lo mismo para un `OPERATOR` en la bandeja con filtros.
- Verificar: `cd frontend && npx vitest run src/features/identity/admin/AuditLogPage.test.tsx src/app/navigation.test.tsx`
- Nota de la build: no hizo falta cambiar `guards.tsx`. `RequireSession` ya guardaba la ruta con su query y `AnonymousOnly` vuelve a ella; con los filtros del registro en la URL (paso 3), la consulta se recupera entera.
- [x] Hecho

### 5. El auditor en "Cuentas de personal" (criterio 11) (20 min)

- Ficheros: `src/features/identity/admin/StaffAccountForm.tsx` (el rol "Auditor", sin departamentos) y `StaffPage.tsx` (el rol en texto en la lista), de la #306.
- Test que lo demuestra: `StaffPage.test.tsx`: alta de un auditor sin departamentos con `role: "AUDITOR"` en el cuerpo, y la lista con "Auditor".
- Verificar: `cd frontend && npx vitest run src/features/identity/admin/StaffPage.test.tsx`
- Nota de la build: `StaffPage.tsx` no cambia: ya muestra `roleLabels[role]`, que incluye "Auditor" desde el paso 1.
- [x] Hecho

### 6. Specs anteriores y prueba manual (criterio 13) (30 min)

- Ficheros:
  - `docs/specs/frontend/001-base-del-frontend/spec.md`: tabla de rutas (`/audit-logs`, roles de `/incidents/new` e `/incidents/:id`), inicio del auditor y el criterio de ruta no permitida (aviso en lugar de redirección).
  - `docs/specs/frontend/008-pantallas-de-administracion/spec.md`: la auditoría en `/audit-logs` y el aviso para los demás roles.
  - `CHANGELOG.md` (junto con el de `identity/013`).
- Test que lo demuestra: prueba manual con el backend real y `auditor@urbanpulse.dev`:
  - entrada, registro con filtros, recarga y 401 simulado borrando el token;
  - `/admin/staff` como auditor: aviso y "Ir a mi área";
  - el `ADMIN` desde "Administración";
  - a 360 y 1366 px, en claro y oscuro, sin desplazamiento horizontal. Con capturas.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`
- Nota de la build: prueba manual con el backend real (perfil `dev`, `auditor@urbanpulse.dev`) y Playwright, 37 comprobaciones en verde: inicio en `/audit-logs`, etiqueta, sin enlaces a incidencias, aviso en `/admin/staff` con la URL pedida e "Ir a mi área", sin desplazamiento horizontal a 360 y 1366 px en claro y oscuro, filtros en la URL y tras recargar, un 401 (token cambiado a mano) que lleva a entrar y vuelve a la misma consulta, y el `ADMIN` desde Administración, con su enlace a la incidencia, "Volver" y la redirección de `/admin/audit-logs`. El foco del aviso se ve con el estilo de foco global de la guía visual. Las capturas van en la PR.
- [x] Hecho

## Revisión (`/code-review`)

- Una URL con una fecha mal formada (`?from=abc`) rompía la pantalla (`RangeError` en el efecto). Ahora `appliedOf` ignora los días y los ids que no tienen la forma del formulario, también `resourceId`.
- "Aplicar filtros" sin cambios vuelve a pedir la lista, como antes de llevar los filtros a la URL.
- "Ver solo sus acciones" y "Quitar" ya no borran lo escrito sin aplicar: el formulario solo se pone al día cuando la URL cambia desde fuera.
- La redirección de `/admin/audit-logs` conserva también el hash.
- Con un test cada uno en `AuditLogPage.test.tsx`.

## Verificación final

- [x] `npm run lint`, `npm run build` y `npm test` en verde (pega el resumen)
  - `npm test`: `Test Files 57 passed (57)` · `Tests 647 passed (647)` (al final, con los arreglos de las revisiones); `npm run build` sin errores; `npm run lint` sin errores (5 avisos `set-state-in-effect` que ya existían en administración)
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1, 2 y 12 → `navigation.test.tsx`
  - Criterio 3 → `AuditLogPage.test.tsx`
  - Criterios 4 y 5 → `AuditLogPage.test.tsx`, `AdminHomePage.test.tsx`
  - Criterio 6 → `AuditLogPage.test.tsx`, `navigation.test.tsx`
  - Criterio 7 → `LoginPage.test.tsx`
  - Criterios 8 y 9 → `navigation.test.tsx`
  - Criterio 10 → los tests de `messageForError` que ya existen
  - Criterio 11 → `StaffPage.test.tsx`
  - Criterio 13 → `npm run build` (tipos exhaustivos)
- [x] Prueba manual con capturas

## ¿Qué haría fallar esto?

- Que una pantalla de otro dueño dependa de la redirección silenciosa → el paso 2 ejecuta la suite entera del frontend antes de seguir.
- Que la query del registro se pierda al volver a entrar → lo cubre el paso 4.
- Que `homeOf` olvide un rol → el `Record<Role, …>` del test y del código no compila.

## Riesgos y notas

- Depende de la #306 (`frontend/017`) para el paso 5: la rama ya la trae (paso 0 del plan de `identity/013`).
- No se fusionaba hasta que el ADR-0021 estuviera en `accepted` (ver el plan de `identity/013`); se aceptó el 2026-12-08 con la #324.
- Tras el `spec-verifier`: `StaffRole` incluye `AUDITOR` y el alta usa `CreatableStaffRole`; las specs 005, 016 y 017 anotan el aviso de acceso denegado; tests del auditor al entrar (`LoginPage.test.tsx`), en `/incidents/:id` y del "Volver" del `ADMIN`.
