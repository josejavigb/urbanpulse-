---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF09, RF10, RF11, RF12]  # validar y rechazar, prioridad, asignación, y resolver, cerrar y reabrir
autor: Jose Javier
fecha: 2026-10-31
---

# 002 · Panel de acciones del personal y reabrir

Issue: #129

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../../lifecycle/023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia el criterio 1, la decisión 1 y el error `INVALID_DEPARTMENT`. Los botones salen de `available-actions` y no de la tabla por rol y estado, "Resolver" solo le sale a quien la empezó, en la ficha de intervención, y el departamento rechazado se avisa en su campo. También cambia el texto del panel sin acciones. Lo demás de esta spec no cambia.

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../../lifecycle/027-rechazar-devolver-y-cerrar/spec.md) cambia la decisión 5 y el criterio 2. Cerrar ya no pide "¿Seguro?", sino qué se ha comprobado.

## Objetivo

Las acciones del ciclo de vida (specs `lifecycle/001`, `002` y `004`) ya existen en la API, pero no en el cliente web: el personal no puede gestionar incidencias desde el móvil, y el ciudadano no puede reabrir una incidencia que se dio por resuelta sin estarlo.

Esta spec añade dos componentes para el detalle de incidencia (`/incidents/:id`, de P5): el panel de acciones del personal y el botón de reabrir del ciudadano. El detalle los monta; esta spec no lo toca.

## Alcance

- Incluye: en `frontend/src/features/lifecycle/`,
  - **`StaffActionPanel`**, con las acciones válidas para el estado de la incidencia y el rol del usuario: validar, rechazar, pedir información, asignar a un departamento, cambiar la prioridad, empezar, resolver, cerrar y reabrir.
  - **`ReopenAction`**, el botón "Reabrir incidencia" del ciudadano, con su motivo.
  - Las llamadas a la API de esas acciones y la regla que decide qué acciones se muestran.
- Fuera de alcance:
  - El detalle en sí y dónde se monta cada componente (P5).
  - La bandeja y el mapa (P4).
  - Cambios en el backend.

## Contrato con el detalle

| Componente | Props | Quién lo monta y cuándo |
|---|---|---|
| `StaffActionPanel` | `{ incidentId: number, status: IncidentStatus, priority?: IncidentPriority, onChanged: () => void }` | El detalle, para `OPERATOR` y `TECHNICIAN` |
| `ReopenAction` | `{ incidentId: number, onChanged: () => void }` | El detalle del ciudadano, cuando el estado es `RESOLVED` |

- `onChanged` se llama después de cada acción que sale bien. El detalle vuelve a cargar sus datos (estado, prioridad e historial).
- El panel lee el rol de `useSession()`. Con un rol sin acciones (`CITIZEN` o `ADMIN`), o mientras se carga la sesión, no muestra nada.

## Acciones (comprobadas en el backend)

Todas son `POST /api/v1/incidents/{id}:<acción>` y responden 200 con la incidencia. El motivo es `reason`: obligatorio, no en blanco y de 2000 caracteres como máximo.

| Acción | Botón | Endpoint | Rol | Estado de origen → destino | Cuerpo |
|---|---|---|---|---|---|
| Validar | Validar | `:validate` | `OPERATOR` | `REPORTED` → `VALIDATED` | `reason` |
| Rechazar | Rechazar | `:reject` | `OPERATOR` | `REPORTED` o `VALIDATED` → `REJECTED` | `reason` |
| Pedir información | Pedir información | `:request-info` | `OPERATOR` | `REPORTED` → `REPORTED` | `reason` |
| Asignar | Asignar a un departamento | `:assign` | `OPERATOR` | `VALIDATED` o `REOPENED` → `ASSIGNED`; en `ASSIGNED`, reasigna sin cambiar el estado. Nunca desde `IN_PROGRESS` | `departmentId` + `reason` |
| Prioridad | Cambiar prioridad | `:set-priority` | `OPERATOR` | Cualquiera salvo `REJECTED` y `CLOSED`; el estado no cambia | `priority` (`LOW`, `MEDIUM`, `HIGH` o `URGENT`) + `reason` |
| Empezar | Empezar | `:start` | `TECHNICIAN` | `ASSIGNED` → `IN_PROGRESS` | sin cuerpo |
| Resolver | Resolver | `:resolve` | `TECHNICIAN` (solo el que la empezó) | `IN_PROGRESS` → `RESOLVED` | `reason` (la nota de resolución) |
| Cerrar | Cerrar | `:close` | `OPERATOR` | `RESOLVED` → `CLOSED` | sin cuerpo |
| Reabrir | Reabrir | `:reopen` | `OPERATOR` (panel) y `CITIZEN`, solo las suyas (`ReopenAction`) | `RESOLVED` → `REOPENED` | `reason` |

Lo que muestra el panel en cada estado:

| Estado | `OPERATOR` | `TECHNICIAN` |
|---|---|---|
| `REPORTED` | Validar, Rechazar, Pedir información, Cambiar prioridad | — |
| `VALIDATED` | Asignar a un departamento, Rechazar, Cambiar prioridad | — |
| `ASSIGNED` | Asignar a un departamento (reasignar), Cambiar prioridad | Empezar |
| `IN_PROGRESS` | Cambiar prioridad | Resolver |
| `RESOLVED` | Cerrar, Reabrir, Cambiar prioridad | — |
| `REOPENED` | Asignar a un departamento, Cambiar prioridad | — |
| `REJECTED`, `CLOSED` | — | — |

Con "—", el panel muestra "No tienes acciones en esta incidencia."

- **Asignar:** selector con los departamentos de `GET /api/v1/departments`, que por defecto solo devuelve los activos.
- **Prioridad:** selector con las cuatro prioridades.

## Decisiones de diseño

1. **"Resolver" se muestra a todo `TECHNICIAN` en `IN_PROGRESS`.** `IncidentResponse` no dice quién la empezó. Si la empezó otro, el backend responde 403 `FORBIDDEN`, y se muestra "Solo el técnico que la empezó puede resolverla." Deuda D-F1.
2. **Reabrir, en dos sitios con la misma regla.** `ReopenAction` es la tarjeta del ciudadano (maqueta 11). En el panel del `OPERATOR`, "Reabrir" es una acción más (maqueta 12). Los dos usan la misma llamada y el mismo formulario de motivo. Después de reabrir, el `OPERATOR` reasigna con "Asignar a un departamento" (`REOPENED` → `ASSIGNED`).
3. **El servidor decide lo que no se sabe en el cliente.** Repetir la misma prioridad da 409 `PRIORITY_UNCHANGED`, y la asignación concurrente, 409 `ASSIGNMENT_CONFLICT`. El panel solo traduce el `code`.
4. **Errores por `code`** con `messageFor(code, textosPropios)`, nunca por el texto. Textos propios:

| `code` | Texto |
|---|---|
| `ASSIGNMENT_CONFLICT` | "No se ha podido asignar." Otra persona la está asignando a la vez. Recarga y vuelve a intentarlo. |
| `PRIORITY_UNCHANGED` | "La incidencia ya tiene esa prioridad." |
| `INCIDENT_NOT_ACCEPTING_PRIORITY` | "Esta incidencia ya no admite cambios de prioridad." Está rechazada o cerrada. |
| `INVALID_DEPARTMENT` | "Ese departamento ya no está disponible." Elige otro de la lista. |
| `INCIDENT_NOT_FOUND` | "No encontramos la incidencia." Puede que no exista o que no sea tuya. |
| `FORBIDDEN` (solo al resolver) | "Solo el técnico que la empezó puede resolverla." |

   Los 409 `INVALID_STATUS_TRANSITION` e `INCIDENT_LOCKED` (otra persona la cambió) usan el texto común de recargar. Un 422 `VALIDATION_ERROR` pone cada `errors[]` debajo de su campo. Un `code` desconocido da el texto genérico.
5. **"Empezar" y "Cerrar" piden confirmación.** No llevan motivo, así que un toque por error cambiaría el estado sin más. Al pulsarlas aparece "¿Seguro?" con "Confirmar" y "Cancelar", y solo "Confirmar" llama a la API.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW).

1. Dado una incidencia en un estado y un usuario con un rol, cuando se muestra el panel, entonces solo ofrece las acciones válidas para ese estado y ese rol (la tabla de "Lo que muestra el panel").
2. Dado una acción con motivo, cuando el usuario la elige, entonces pide el campo "Motivo", con contador n/2000, y no envía si está vacío; "Asignar" pide además el departamento, y "Cambiar prioridad", la prioridad. Dado "Empezar" o "Cerrar", cuando el usuario las pulsa, entonces no llaman a la API hasta que se confirma el "¿Seguro?" (decisión 5).
3. Dado una acción que termina bien, cuando responde la API, entonces se llama a `onChanged` y se muestra una confirmación en una región `aria-live`.
4. Dado un error de la API (409 por cambio concurrente: mensaje de recargar; 403; 404; 422 con los errores de campo), cuando llega, entonces se muestra según el `code` del ProblemDetail con `messageFor(code)`, nunca según el texto. Dado un `code` desconocido, cuando llega, entonces se muestra un mensaje genérico.
5. Dado una pantalla de 360 px (mobile-first), cuando se muestran el panel y `ReopenAction`, entonces los botones miden 48 px y los estados van con texto, no solo con color.
6. Dado los componentes de esta spec, cuando se ejecutan sus tests de Vitest + Testing Library + MSW, entonces cubren la matriz por rol y estado, la validación del motivo, el éxito y los errores.
7. Dado `ReopenAction` montado solo, sin el panel, cuando se prueba con MSW, entonces funciona de forma independiente: con el motivo vacío no envía, el éxito llama a `onChanged`, y el 404 y el 409 muestran su mensaje por `code`.

## Contrato (ADR-0008)

Sin cambios en la API: usa los endpoints de arriba y `GET /api/v1/departments`. `docs/api/openapi.json` no cambia.

## Eventos (ADR-0004)

- Publica: ninguno en el cliente. Cada acción publica en el backend lo que ya publicaba.
- Consume: ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **P5 (detalle, `@juanjosolerg`):** monta `StaffActionPanel` y `ReopenAction` según "Contrato con el detalle".
- **Base del frontend (P1):**
  - se añade `frontend/src/test/renderWithSession.tsx`, para probar un componente suelto con la sesión de un rol;
  - se añade `frontend/src/ui/SelectField.tsx`, el desplegable con etiqueta, opción inicial y error enlazado que usan "Asignar" y "Cambiar prioridad". Lo pidió Nacho en la revisión de la #131, para que otros bloques (la categoría de la nueva incidencia, de P2) lo reutilicen;
  - se añade `messageForError(error, textosPropios)` a `frontend/src/lib/errors.ts`: el texto de cualquier error de una llamada a la API (el de su `code` si es un `ApiError`, el genérico si no). También a petición de Nacho en la revisión: lo usan los formularios del panel. `LoginPage` y `RegisterPage` todavía no lo usan: cambiarlas queda pendiente de Nacho.

  No cambia nada de lo que ya había.
- **Backend:** ninguno.

## Supuestos

1. `[CONFIRMADO]` La matriz de acciones es la del backend en develop (`LifecycleAction`, `StatusChangeService`, `AssignmentService`, `PriorityService` e `IncidentStatus.canTransitionTo`).
2. `[CONFIRMADO]` El rol del usuario sale de `useSession()`.
3. `[CONFIRMADO]` `GET /api/v1/departments` devuelve por defecto solo los departamentos activos.
4. `[CONFIRMADO]` `IncidentResponse` no dice qué técnico empezó la incidencia (decisión 1).

## Deuda técnica

Se registra en `docs/specs/frontend/deuda-tecnica.md`.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-F1 | "Resolver" se muestra a todo técnico en `IN_PROGRESS`; si la empezó otro, el 403 se traduce a un texto propio | Los técnicos confundan el botón con una acción suya | Consultar el técnico de la asignación activa (`GET /api/v1/incidents/{id}/assignments`) o que `IncidentResponse` lo traiga |

## Preguntas abiertas

Ninguna.
