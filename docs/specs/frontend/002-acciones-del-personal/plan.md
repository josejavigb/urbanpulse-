# Plan · frontend/002 · Panel de acciones del personal y reabrir

Spec: [spec.md](spec.md) · Issue: #129 (`Closes #129`) · Rama: `feature/frontend-staff-actions`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el frontend pasando el lint, compilando y con los tests en verde. Todos los comandos se ejecutan desde `frontend/`.

Ficheros nuevos en `frontend/src/features/lifecycle/` (el módulo de P3 en el cliente):

- `lifecycleApi.ts`: las llamadas a la API.
- `availableActions.ts`: qué acciones se muestran por estado y rol.
- `lifecycleMessages.ts`: los textos propios de los `code` de error.
- `ReasonForm.tsx`, `AssignForm.tsx`, `PriorityForm.tsx` y `ConfirmForm.tsx` (el "¿Seguro?" de "Empezar" y "Cerrar"): los formularios. El desplegable es `frontend/src/ui/SelectField.tsx`, en la base (lo pidió Nacho en la revisión de la #131).
- `ReopenAction.tsx` y `StaffActionPanel.tsx`: los dos componentes del contrato.
- `lifecycle.css`: la maqueta del panel, solo con variables `--up-*`.

### 0. Línea base

- Comprobar que el frontend pasa lo que ejecuta el CI.
- Verificar: `npm ci && npm run lint && npm run build && npm test`.
- [x] Hecho: lint y build en verde; 19 ficheros y 106 tests. En esta máquina, en paralelo, algunos tests de la base que montan la aplicación entera agotan los 5 s; en serie (`--no-file-parallelism`) pasan todos, y el CI de develop está en verde con el mismo commit.

### 1. Llamadas a la API de las acciones

- Ficheros: `features/lifecycle/lifecycleApi.ts`, con los tipos generados de `src/api/generated/api`:
  - `runAction`, con dos sobrecargas: `runAction(incidentId, action, reason)` para `validate`, `reject`, `request-info`, `resolve` y `reopen`, con el motivo obligatorio, y `runAction(incidentId, action)` sin cuerpo para `start` y `close`;
  - `assign(incidentId, departmentId, reason)`;
  - `setPriority(incidentId, priority, reason)`;
  - `fetchActiveDepartments()`.
- Test que lo demuestra: `lifecycleApi.test.ts` (MSW).
  - Cada llamada va a su ruta, con su método y su cuerpo: `:start` y `:close` sin cuerpo, `:assign` con `departmentId` y `reason`, `:set-priority` con `priority` y `reason`.
  - Un ProblemDetail llega como `ApiError` con su `code`.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 20 ficheros y 112 tests (6 nuevos).

### 2. Qué acciones se muestran por estado y rol

- Ficheros: `features/lifecycle/availableActions.ts`. Una función pura `availableActions(status, role)` que devuelve la lista ordenada de acciones (la primera es la principal), según la tabla de la spec.
- Test que lo demuestra (criterio 1): `availableActions.test.ts`.
  - Los 8 estados × `OPERATOR` y `TECHNICIAN` dan exactamente lo de la tabla.
  - `CITIZEN` y `ADMIN` no tienen ninguna acción en ningún estado.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 21 ficheros y 131 tests (19 nuevos).

### 3. Formulario de motivo y `ReopenAction`

- Ficheros:
  - `features/lifecycle/ReasonForm.tsx`:
    - título, "Motivo" con `TextField` (`multiline`, `showCounter`, `maxLength` 2000), "Cancelar" y el botón de confirmar;
    - valida el vacío ("Escribe el motivo.") y pone los `errors[]` del 422 en su campo.
  - `features/lifecycle/lifecycleMessages.ts`: los textos propios de la spec.
  - `features/lifecycle/ReopenAction.tsx`:
    - tarjeta "¿Sigue igual?" (maqueta 11) con el botón "Reabrir incidencia", que abre `ReasonForm`;
    - al terminar bien llama a `onChanged` y muestra "Incidencia reabierta.".
  - `features/lifecycle/lifecycle.css`.
  - `src/test/renderWithSession.tsx`: monta un componente con la sesión de un rol (`saveSession` + `SessionProvider`) y espera a `GET /users/me`.
- Test que lo demuestra (criterios 2, 3, 4 y 7): `ReopenAction.test.tsx` (MSW, como `CITIZEN`).
  - Con el motivo vacío, no envía y muestra "Escribe el motivo.".
  - El contador marca n / 2000.
  - Al terminar bien llama a `onChanged` y la confirmación sale en `role="status"`.
  - Un 404 `INCIDENT_NOT_FOUND`, un 409 `INVALID_STATUS_TRANSITION` y un 422 con `errors[reason]` muestran su texto; un `code` desconocido, el genérico.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 22 ficheros y 140 tests (9 nuevos).

### 4. Asignar, prioridad y `StaffActionPanel`

- Ficheros:
  - `frontend/src/ui/SelectField.tsx` (empezó en `features/lifecycle/` y pasó a `ui/` en la revisión): `<select>` con etiqueta, opción inicial configurable y error enlazado, con las clases `up-field` de la base. Lo prueba `ui/SelectField.test.tsx`.
  - `features/lifecycle/ConfirmForm.tsx`: el "¿Seguro?" con "Confirmar" y "Cancelar" de "Empezar" y "Cerrar".
  - `features/lifecycle/AssignForm.tsx`: departamentos de `fetchActiveDepartments()` (cargando, error y lista vacía) y motivo.
  - `features/lifecycle/PriorityForm.tsx`: la prioridad actual con `PriorityBadge` (o "Sin prioridad"), el selector y el motivo.
  - `features/lifecycle/StaffActionPanel.tsx`:
    - tarjeta "Acciones del personal" con el rol y "Solo aparece lo que puedes hacer con este estado." (maquetas 07 y 12);
    - un botón por acción de `availableActions` ("Rechazar" en rojo, la principal en azul, el resto secundarias);
    - el formulario de la acción elegida debajo;
    - "Empezar" y "Cerrar" muestran "¿Seguro?" con "Confirmar" y "Cancelar" (spec, decisión 5), y solo "Confirmar" llama a la API;
    - "No hay acciones para este estado." si no hay ninguna.
- Test que lo demuestra (criterios 1 a 6): `StaffActionPanel.test.tsx` (MSW, con `renderWithSession`).
  - **Matriz:** cada estado con `OPERATOR` y `TECHNICIAN` muestra solo sus botones; `CITIZEN` y `ADMIN` no ven el panel.
  - **Motivo:** cada acción con motivo no envía vacío; el contador marca n / 2000.
  - **Asignar:** lista los departamentos y envía `departmentId` y `reason`; sin departamento no envía; 422 `INVALID_DEPARTMENT` y 409 `ASSIGNMENT_CONFLICT` muestran su texto.
  - **Prioridad:** envía `priority` y `reason`; 409 `PRIORITY_UNCHANGED` e `INCIDENT_NOT_ACCEPTING_PRIORITY` muestran su texto.
  - **Sin motivo:** "Empezar" y "Cerrar" no llaman a la API sin confirmar, ni si se cancela el "¿Seguro?"; al confirmar, la llaman sin cuerpo.
  - **Resolver:** un 403 muestra "Solo el técnico que la empezó puede resolverla.".
  - **Éxito y errores comunes:** al terminar bien llama a `onChanged` y la confirmación sale en `role="status"`; un 409 `INVALID_STATUS_TRANSITION` muestra el texto de recargar.
  - **Accesibilidad:** cada botón y campo tiene su nombre accesible (`getByRole`).
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 23 ficheros y 185 tests (45 nuevos).

### 5. Documentación

- Ficheros:
  - `docs/specs/frontend/deuda-tecnica.md` (nuevo): D-F1.
  - `CHANGELOG.md`: `[Unreleased]`, `Added`.
  - `frontend/README.md`: en "Estructura de `src/`", `features/lifecycle/` y `renderWithSession`.
  - Esta spec pasa a `implementada` y este plan queda con los pasos marcados.
- Verificar: `npm run lint && npm run build && npm test`; `docs/api/openapi.json` sin cambios (`git diff --quiet origin/develop -- docs/api/openapi.json`).
- [x] Hecho

## Verificación final

- [x] `npm run lint && npm run build && npm test` en verde: 23 ficheros y 190 tests (línea base 106).
- [x] `docs/api/openapi.json` sin cambios.
- [x] Subagente `spec-verifier` con la ruta de la spec: listo. Se corrigieron sus puntos menores: "Cancelar" mientras cargan los departamentos, tests del 422 en `departmentId` y `priority`, y exports sin uso. `/code-review` del diff: se corrigieron la región `aria-live` siempre presente, los `errors[]` sin campo en el aviso, que la acción elegida se cierre al cambiar el estado, el motivo obligatorio en la firma de `runAction` y los títulos en un solo sitio.
- [x] Cada criterio de aceptación tiene su test:

| # | Criterio | Tests |
|---|---|---|
| 1 | Solo las acciones válidas para estado y rol | `availableActions.test.ts`, `StaffActionPanel.test.tsx` |
| 2 | Motivo con contador, no envía vacío; departamento y prioridad obligatorios; "Empezar" y "Cerrar" con confirmación | `ReopenAction.test.tsx`, `StaffActionPanel.test.tsx` |
| 3 | Éxito: `onChanged` y confirmación `aria-live` | `ReopenAction.test.tsx`, `StaffActionPanel.test.tsx` |
| 4 | Errores por `code` (409, 403, 404, 422, desconocido) | `lifecycleApi.test.ts`, `ReopenAction.test.tsx`, `StaffActionPanel.test.tsx` |
| 5 | 48 px, 360 px, estados con texto | Componentes de `ui/` (`Button`, `TextField` y `.up-field__control`, que también usa `SelectField`, miden 48 px con `--up-tap`) y `lifecycle.css` en una columna; rol y prioridad con texto en `StaffActionPanel.test.tsx`. La revisión manual a 360 px queda para cuando P5 monte el panel en el detalle |
| 6 | Tests con MSW de matriz, motivo, éxito y errores | Los cuatro ficheros de test |
| 7 | `ReopenAction` independiente | `ReopenAction.test.tsx` |

## ¿Qué haría fallar esto?

- **Una acción que el backend rechaza aparece en el panel:** la tabla de `availableActions` está copiada del backend y la prueba entera `availableActions.test.ts`.
- **Un texto de error sale del `message` del servidor:** todos pasan por `messageFor(code, lifecycleMessages)`.
- **Se envía un motivo vacío:** `ReasonForm` lo valida antes de enviar (criterio 2).
- **Un toque por error empieza o cierra una incidencia:** "Empezar" y "Cerrar" piden confirmación (decisión 5).
- **Un color escrito a mano:** `lifecycle.css` solo usa `--up-*`.

## Riesgos y notas

- **D-F1:** un técnico puede ver "Resolver" en una incidencia que empezó otro; el 403 lo explica.
- **Los componentes no se ven en la app hasta que P5 los monte en el detalle.** Esta PR solo los deja listos y probados.
