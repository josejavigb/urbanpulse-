---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11, RF14]        # pendiente de la v1 V1-04, parte de lifecycle (deuda D-L4 y D-L5)
autor: Jose Javier
fecha: 2026-12-05
---

# 010 · Técnicos limitados a sus departamentos

Issue: #225

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia los criterios 2, 4, 5, 6 y 19 a 22 y la decisión P-2. Fuera de sus departamentos, `:start` da 404, y el botón "Empezar" sale de `available-actions`. Lo demás de esta spec no cambia.

## Objetivo

Hoy cualquier `TECHNICIAN` acepta (`:start`) cualquier incidencia en `ASSIGNED`, y nadie avisa a los técnicos cuando se asigna una incidencia a su departamento (deuda D-L5). La spec `identity/011` (#235, PR #280) ya relaciona técnicos y departamentos y lo expone en `identity.UserDirectory`.

Esta spec aplica esa relación en `lifecycle`:

- un técnico solo empieza incidencias asignadas a uno de sus departamentos;
- al asignar o reasignar, `lifecycle` publica un evento público de asignación, que usan los avisos de esta spec y el panel de operación (DD-006);
- cada técnico del departamento recibe un aviso, y un correo si lo tiene activado, una sola vez aunque el evento llegue repetido.

Es la parte de `lifecycle` del pendiente V1-04 (`docs/reparto.md`).

## Alcance

- Incluye:
  - Comprobar el departamento en `StatusChangeService.start` antes de cambiar el estado.
  - El evento público nuevo `IncidentAssigned`, publicado por `AssignmentService.assign` al asignar y al reasignar.
  - Un listener nuevo en `NotificationListener` que avisa a los técnicos del departamento, con correo según su preferencia (spec `lifecycle/005`).
  - `scripts/demo-data`: el técnico que empieza una incidencia es de su departamento (lo pide la spec `identity/011`).
  - En el frontend, la pantalla de acciones del personal (spec `frontend/002`) oculta "Empezar" a un técnico cuando el departamento de la asignación activa no está entre los suyos (decisión P-2).
  - La deuda: D-L5 se cierra y D-L4 se actualiza, en `docs/specs/lifecycle/deuda-tecnica.md`.
- Fuera de alcance:
  - La cola del técnico en la bandeja (`search`): ver "Decisiones", P-1.
  - Asignar directamente a un técnico y los equipos o cuadrillas (D-L4, sigue abierta).
  - Reasignar una incidencia ya empezada (D-L7).
  - El acceso del personal a las incidencias por departamento (#192, `incidents`), el mapa y los indicadores del técnico (D-S2 y DD-006, `search`).
  - La tabla de resumen `incident_facts` del DD-006: la hace `search` con el evento de esta spec.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Empezar solo lo de sus departamentos**

1. Dado un técnico del departamento A y una incidencia en `ASSIGNED` cuya asignación activa es de A, cuando llama a `POST /api/v1/incidents/{id}:start`, entonces responde 200, la incidencia pasa a `IN_PROGRESS` y el técnico queda guardado en la asignación activa, como hoy.
2. Dado un técnico del departamento A y una incidencia en `ASSIGNED` asignada a B, cuando llama a `:start`, entonces responde 403 `FORBIDDEN` y no cambia nada: ni el estado, ni la asignación, ni hay `StatusChange`, `IncidentStatusChanged` ni auditoría.
3. Dado un técnico de los departamentos A y B, cuando empieza una incidencia asignada a B, entonces responde 200.
4. Dado un técnico sin departamentos, cuando llama a `:start` sobre cualquier incidencia en `ASSIGNED`, entonces responde 403 `FORBIDDEN` y no cambia nada.
5. Dado un técnico que pertenece al departamento A y A está dado de baja, cuando llama a `:start` sobre una incidencia asignada a A, entonces responde 403 `FORBIDDEN` (`identity` solo cuenta los departamentos activos, spec `identity/011`, Q-3). La incidencia sigue en `ASSIGNED` hasta que un operador la reasigna a un departamento activo; después, un técnico de ese departamento puede empezarla.
6. Dado el orden de los errores de `:start`, entonces es: rol (401 sin token, 403 sin `TECHNICIAN`), incidencia (404 si no existe), estado (409 `INVALID_STATUS_TRANSITION` si no está en `ASSIGNED`) y, por último, departamento (403 `FORBIDDEN`). Es el mismo orden que `:resolve` (spec `lifecycle/002`, decisión 6): una incidencia que no existe da 404 y una que no está en `ASSIGNED` da 409, nunca 403.
7. Dado que la consulta de los departamentos del técnico falla (`UserDirectory.departmentIdsOf` lanza una excepción), cuando llama a `:start`, entonces responde 500 `INTERNAL_ERROR` y no cambia nada. Un fallo nunca se trata como "sin departamentos" ni como "todos".
8. Dado dos técnicos del mismo departamento que llaman a `:start` a la vez sobre la misma incidencia, entonces uno recibe 200 y el otro 409, como hoy: la incidencia se lee con bloqueo de fila antes de comprobar el departamento.

**Evento de asignación**

9. Dado un operador que asigna una incidencia en `VALIDATED` o `REOPENED` al departamento A, cuando se confirma la transacción, entonces se publica `IncidentAssigned` con el id de la incidencia, A y como `occurredAt` el instante en que empieza la asignación nueva (`startedAt` de la asignación). Coincide con el `createdAt` del `StatusChange` que se guarda, también al reasignar (`ASSIGNED -> ASSIGNED`). `IncidentStatusChanged` y la auditoría se siguen publicando como hoy.
10. Dado un operador que reasigna una incidencia en `ASSIGNED` del departamento A al B, cuando se confirma, entonces se publica `IncidentAssigned` con B. Como hoy, se guarda un `StatusChange` `ASSIGNED -> ASSIGNED` pero no se publica `IncidentStatusChanged`.
11. Dado que `:assign` falla (403, 404, 409, 422 `INVALID_DEPARTMENT` o el choque del índice único), entonces no se publica `IncidentAssigned`.

**Avisos al departamento**

12. Dado una incidencia asignada al departamento A, que tiene tres técnicos activos, cuando se procesa `IncidentAssigned`, entonces cada uno de los tres recibe un aviso de la incidencia, con su título, y nadie más.
13. Dado ese mismo evento entregado dos veces (entrega al menos una vez, ADR-0004), cuando se procesa la segunda vez, entonces no se crea ningún aviso más ni se envía ningún correo más. La clave de idempotencia sale solo de campos del evento.
14. Dado un técnico del departamento con el correo activado (spec `lifecycle/005`), cuando recibe el aviso, entonces el aviso nace en `PENDING` y se envía el correo como en los demás avisos, una sola vez. Un técnico con el correo desactivado solo recibe el aviso en la app.
15. Dado un departamento sin técnicos, o dado de baja cuando se procesa el evento, entonces no se crea ningún aviso y el evento se da por procesado.
16. Dado una reasignación de A a B, entonces se avisa a los técnicos de B. A los de A no se les avisa de nada (decisión P-3).
17. Dado que la consulta de los técnicos del departamento falla, entonces el listener falla, no se crea ningún aviso parcial que impida reintentar y la publicación queda incompleta para reenviarse (ADR-0004). Al reenviarla, los técnicos que ya tenían el aviso no reciben otro (criterio 13).

**Datos de demo**

18. Dado el perfil `dev` con los técnicos de ejemplo de la spec `identity/011`, cuando se ejecuta `node scripts/demo-data/generate.mjs`, entonces cada incidencia que se empieza la empieza un técnico de su departamento asignado, y ninguna petición `:start` recibe 403. Los tests de `scripts/demo-data` lo comprueban.

**Botón "Empezar" en la pantalla (decisión P-2)**

19. Dado un técnico cuyos departamentos (los de `GET /api/v1/users/me`, spec `identity/011`) no incluyen el departamento de la asignación activa, cuando ve una incidencia en `ASSIGNED`, entonces no se muestra "Empezar".
20. Dado un técnico de ese departamento, entonces sí se muestra "Empezar".
21. Dado un técnico sin departamentos, entonces no se muestra "Empezar".
22. Dado que falla la carga de `/users/me` o la del departamento de la asignación, entonces no se muestra "Empezar" y la pantalla no se rompe. El servidor sigue protegiendo con 403 (criterio 2). Tests con Vitest, Testing Library y MSW.

**General**

23. Tests unitarios (`StatusChangeService`, `AssignmentService`, `NotificationListener` con `UserDirectory` simulado), web (403 `FORBIDDEN` en `:start` con ProblemDetail) e integración con Testcontainers (el flujo asignar → aviso a los técnicos → empezar con un técnico de otro departamento y con uno del suyo, y la reasignación). Después, `ModularityTests`, `OpenApiContractTest` y `./mvnw -B verify` pasan enteros.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:start` | TECHNICIAN | — | 200 `IncidentResponse` | 401, 403 `FORBIDDEN` (sin el rol **o fuera de sus departamentos**), 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION` o `INCIDENT_LOCKED` |

No cambia ninguna ruta, DTO ni código de error: `:start` ya documenta 403 `FORBIDDEN`. Solo cambia la descripción del 403 en `IncidentLifecycleController` (hoy "Rol no permitido"), así que se regenera `docs/api/openapi.json` (spec `identity/007`).

## Eventos (ADR-0004)

- Publica (nuevo, API pública de `lifecycle`, en el paquete raíz):

  ```java
  /**
   * Una incidencia se ha asignado o reasignado a un departamento (spec lifecycle/010). Se publica dentro de la
   * transacción de :assign. occurredAt es el instante en que empieza la asignación nueva (startedAt de la
   * asignación), el mismo que el del StatusChange que se guarda, también al reasignar (ASSIGNED -> ASSIGNED);
   * al reasignar lo que no se publica es IncidentStatusChanged.
   */
  public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt) {}
  ```

  Lo consumen el aviso a los técnicos (esta spec) y la tabla de resumen del panel de operación (DD-006, 7.2, `search`).
- Publica, sin cambios: `IncidentStatusChanged` (solo si cambia el estado) y `AuditableAction` `INCIDENT_ASSIGNED` e `INCIDENT_STARTED`.
- Consume (nuevo): `IncidentAssigned`, en `NotificationListener`. Clave de idempotencia `IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`, única por destinatario como las demás (`notifications`, spec `lifecycle/003`, decisión 6).

## Datos (ADR-0005)

Ninguna tabla ni columna nueva. Los avisos usan la tabla `notifications` y su índice único `(event_key, recipient_id)`.

## Impacto en otros módulos

- **identity (Ignacio, PR #280):** solo se usan `UserDirectory.departmentIdsOf` y `technicianIdsIn`, ya públicos. P3 → P1 está permitido. No se cambia nada de `identity`.
- **search (Javi y Juanjo):** el evento `IncidentAssigned` es el "evento de asignación" que pide el DD-006 (7.2) para `department_id` de `incident_facts`. Lo revisa Javi. El permiso del técnico en el panel no sale del evento sino de las fuentes vigentes (DD-006, 7.5), como ya dice el DD. La cola del técnico en la bandeja es de `search`: P-1.
- **incidents (Fernando, #192):** ninguno directo. Su alcance por departamento usará la misma fachada de `identity`.
- **frontend (pantalla de acciones del personal, spec `frontend/002`, de `lifecycle`):** oculta "Empezar" según la decisión P-2. Usa el departamento asignado que ya muestra el detalle (#275, Juanjo), sin cambiar su componente, y los `departments` de `GET /api/v1/users/me`.
- **`scripts/demo-data`:** el plan elige el técnico entre los del departamento asignado. Para saberlo, el script lee `departments` de `GET /api/v1/users/me` con el token de cada técnico (spec `identity/011`, criterio 14).
- **`scripts/volume-data`:** no cambia. La carga por SQL no pasa por `:start` ni publica eventos.

## Supuestos

- `[CONFIRMADO]` La pertenencia se consulta a `identity` en cada `:start` y en cada aviso, no se guarda en `lifecycle` ni va en el token (spec `identity/011`).
- `[CONFIRMADO]` Un departamento dado de baja no cuenta: sus incidencias asignadas sin empezar quedan bloqueadas hasta que el operador las reasigna a uno activo (spec `identity/011`, Q-3). `:assign` ya acepta `ASSIGNED` como origen de una reasignación.
- `[INFERIDO]` El departamento se comprueba contra la asignación activa (`endedAt` nulo), que toda incidencia en `ASSIGNED` tiene (spec `lifecycle/002`, decisión 6). Si falta, es un fallo (500), como hoy.
- `[INFERIDO]` `:start` lee la incidencia con bloqueo (`findByIdForUpdate`) antes de comprobar el departamento, como `:resolve`. Así se cumple el orden del criterio 6 y una reasignación simultánea no deja empezar con el departamento antiguo.
- `[INFERIDO]` Se avisa a los técnicos que el departamento tiene cuando se procesa el evento, no cuando se publicó. Si un técnico entra en el departamento entre la publicación y un reenvío, también recibe el aviso. Es aceptable: es un aviso, no un permiso.
- `[INFERIDO]` El evento lleva solo `incidentId`, `departmentId` y `occurredAt`, lo que pide el DD-006. Sin actor ni departamento anterior: ningún consumidor los necesita. Si el operador que asigna es también técnico del departamento (roles combinados, #265), recibe el aviso.
- `[INFERIDO]` Reasignar al mismo departamento publica otro evento y vuelve a avisar: es una acción nueva del operador, con su motivo.
- `[INFERIDO]` El texto del aviso es "Nueva incidencia asignada a tu departamento: <título>", en `NotificationMessages`, sin el nombre del departamento (evita otra consulta a `identity`).

## Decisiones

- **P-2. Botón "Empezar" en la pantalla (José, spec `frontend/002`).** Se oculta "Empezar" a un técnico cuando el departamento de la asignación activa no está entre sus departamentos (los de `GET /api/v1/users/me`, spec `identity/011`). El servidor sigue protegiendo con 403. Va en esta misma spec y PR, porque la pantalla de acciones del personal es de `lifecycle` (spec `frontend/002`).
- **P-3. Aviso al departamento anterior en una reasignación (José).** Al reasignar solo se avisa al departamento nuevo. Al anterior no, para no generar avisos sin acción.
- **P-1. Cola del técnico (Javi, `search`, revisión de la #286).** La cola del técnico en la bandeja (`StaffIncidentInboxService`) la limita Javi en `search`, con una spec aparte, cuando se fusione esta. Esta spec no la implementa.
- **P-4. D-L4: asignar a un técnico concreto y equipos (el equipo).** El RF11 se completa con la #301: asignar a un técnico concreto o a un equipo del departamento. Esta spec cubre el departamento y el técnico que acepta.

## Preguntas abiertas

Ninguna.

## Deuda técnica

Se actualiza `docs/specs/lifecycle/deuda-tecnica.md` en esta misma PR, en la fase de build:

- **D-L5: cerrada** con esta spec. El técnico solo empieza incidencias de sus departamentos y se avisa al departamento al asignar. La cola por departamento queda en P-1 (`search`).
- **D-L4: sigue abierta** hasta la #301, que la cierra, y se actualiza: el RF11 permite asignar a "departamento, equipo o técnico"; con esta spec se cubren el departamento y el técnico al aceptar, pero no asignar directamente a un técnico ni los equipos, que llegan con la #301 (P-4).
