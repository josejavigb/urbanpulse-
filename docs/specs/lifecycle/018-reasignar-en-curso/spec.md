---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11, RF14]        # deuda D-L7
autor: Jose Javier
fecha: 2026-12-08
---

# 018 · Reasignar una incidencia en curso

Issue: #226 · Deuda: D-L7 · Depende de: spec [`lifecycle/015`](../015-asignar-a-tecnico-o-equipo/spec.md) (#301, PR #317, ya en `develop`)

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia el criterio 6 y el contrato de `:resolve`. Si la incidencia se reasigna a otro departamento, el técnico anterior recibe 404. Si sigue en el suyo, 409 como hasta ahora. Lo demás de esta spec no cambia.

> **Nota (2026-12-27):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) cambia la decisión 9 y el criterio 19: el estado de origen va en `fromStatus`, no en el texto de la auditoría.

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) añade `:return`. El técnico puede devolver la que empezó, así que `:assign` ya no es la única acción que lleva a `ASSIGNED` (decisión 2 y fuera de alcance).

## Objetivo

Hoy `:assign` solo acepta `VALIDATED`, `REOPENED` y `ASSIGNED`. Si el técnico que empezó una incidencia no puede seguir (baja, vacaciones, se equivocó de departamento), la incidencia se queda en `IN_PROGRESS` a su nombre hasta que la resuelva: nadie más puede resolverla y el operador no puede moverla (deuda D-L7).

Esta spec permite al `OPERATOR` reasignar una incidencia en `IN_PROGRESS` a otro departamento, técnico o equipo, con motivo. La incidencia **vuelve a `ASSIGNED`** y quien la tenía empezada deja de poder resolverla y aportar.

Origen de cada parte:

- **[Reglas del proyecto]** ADR-0003 (propiedad: la tabla de transiciones es de `incidents`), ADR-0004 (eventos al menos una vez), ADR-0005, ADR-0008, "Bloques y propiedad" de `AGENTS.md`, la deuda D-L7 y las specs `lifecycle/002`, `010`, `014`, `015` e `incidents/011`.
- **[Apuntes]** Máquina de estados explícita (cada transición declarada en un único sitio), bloqueo pesimista de fila para serializar acciones sobre el mismo agregado, *Idempotent Consumer* para los avisos y "la solución más sencilla que cumpla los atributos de calidad".

## Alcance

- Incluye:
  - `:assign` acepta `IN_PROGRESS` como origen, con el mismo cuerpo que define la spec 015 (`departmentId`, `technicianId` o `teamId` opcionales, `reason` obligatorio). No hay endpoint nuevo.
  - La transición `IN_PROGRESS → ASSIGNED` en `IncidentStatus.canTransitionTo` (código de `incidents`, P2; lo revisa Fernando).
  - El `StatusChange` `IN_PROGRESS → ASSIGNED`, `IncidentStatusChanged`, `IncidentAssigned` (sin cambios de firma), un evento interno de `lifecycle` con el técnico que la tenía empezada, la auditoría `INCIDENT_ASSIGNED` y la métrica de la spec 014.
  - Un aviso nuevo al técnico que la tenía empezada, además de los avisos de la asignación nueva (specs 010 y 015).
  - Frontend del operador: "Asignar" también en `IN_PROGRESS`, con un aviso en el formulario.
  - Actualizar en la PR del build: D-L7 (se cierra), `.agents/context/domain.md` (regla 5 y diagrama), `docs/specs/lifecycle/README.md` y la nota 8b de la spec 001, que hoy dicen que `IN_PROGRESS` no se reasigna.
- Fuera de alcance:
  - Que el técnico "devuelva" la incidencia por su cuenta (una acción del técnico): no la pide la #226 y el operador ya puede hacerlo.
  - Reasignar desde `RESOLVED`: el camino sigue siendo reabrir (`:reopen`) y asignar.
  - Pasar el trabajo al técnico nuevo sin que la acepte (seguir en `IN_PROGRESS` con otro técnico): ver la decisión 1.
  - La regla de aportar en sí: es de `incidents/011` y se implementa en `TechnicianIncidentAccess.canContribute` (ver la decisión 4).
  - Cambios en `search` (bandeja, mapa, panel): ver "Impacto".

## Decisiones de diseño

1. **Vuelve a `ASSIGNED`, no se queda en `IN_PROGRESS`.** **[Reglas del proyecto]**
   - `technicianId` de la asignación es "quien la aceptó con `:start`" (spec 002, decisión 6; spec 015, "Datos"). Dejarla en `IN_PROGRESS` con otro técnico guardaría como aceptada una incidencia que nadie ha aceptado.
   - Así el técnico nuevo pasa por `:start`, con todas sus comprobaciones: departamento (spec 010) y técnico o equipo designado (spec 015). No hace falta repetirlas en `:assign`.
   - Es lo que propone la #226 y lo que dice D-L7 ("`IN_PROGRESS → ASSIGNED` en `canTransitionTo`").
   - Queda en el historial como un cambio de estado real (`IN_PROGRESS → ASSIGNED`), y el panel del DD-006 la sigue contando en `inResolution` (`ASSIGNED` e `IN_PROGRESS`), así que sus indicadores no saltan.
2. **La transición se declara en `IncidentStatus.canTransitionTo`.** **[Apuntes]** máquina de estados en un único sitio; **[Reglas del proyecto]** la tabla es de `incidents` (spec 002, decisión 3). `IN_PROGRESS` pasa a admitir `RESOLVED` y `ASSIGNED`. `:assign` sobre `IN_PROGRESS` pasa por `IncidentService.changeStatus`, igual que desde `VALIDATED` y `REOPENED`: no es un caso especial como la reasignación en `ASSIGNED` (spec 002, decisión 9). Solo `:assign` pide `ASSIGNED` como destino, así que ninguna otra acción gana este camino.
3. **Mismo `:assign`, mismas reglas.** Rol `OPERATOR`, motivo obligatorio (hasta 2000 caracteres), departamento activo, técnico o equipo opcional del departamento (spec 015) y el mismo orden de errores (spec 015, criterio 9). Se puede reasignar al mismo departamento, al mismo equipo o incluso al mismo técnico (spec 002, decisión 7): en todos los casos vuelve a `ASSIGNED` y hay que empezarla de nuevo. Reasignarla al mismo técnico se permite (decidido en la revisión de la PR #331): no tiene regla propia ni se rechaza con 422.
4. **Quien la tenía empezada pierde el permiso de resolver y de aportar.** **[Reglas del proyecto]** `incidents/011` (criterio 6) y la respuesta de Fernando en la #317 (Q-4 de la spec 015): "a partir de `:start`, solo aporta el técnico que empezó esa asignación" y "una reasignación confirmada se aplica en la siguiente petición, aunque la sesión siga abierta".
   - No hace falta guardar nada nuevo: se cierra su asignación (`endedAt`) y la nueva nace sin `technicianId`. Toda regla que lee la asignación vigente deja de reconocerle.
   - `:resolve`: la incidencia ya está en `ASSIGNED`, así que responde 409 `INVALID_STATUS_TRANSITION` (spec 002, orden de errores), sea quien sea.
   - Comentarios y adjuntos: `TechnicianIncidentAccess.canContribute` (de `incidents/011`, que implementa `lifecycle`) responde `false` para él, porque no es el técnico que empezó la asignación vigente ni el designado. La API responde 403 `FORBIDDEN` si todavía la ve (mismo departamento) y 404 si ya no (otro departamento; lectura por departamento, `incidents/011`).
   - Si el operador lo designa otra vez a él (decisión 3), recupera lo que da ser el designado (aportar antes de `:start` y empezarla), no lo que daba haberla empezado.
5. **Lo que ya hizo se conserva.** Su asignación cerrada guarda su `technicianId`, así que el historial de asignaciones muestra quién la tuvo. Sus comentarios y adjuntos no se tocan. No hay migración.
6. **Concurrencia.** **[Apuntes]** bloqueo pesimista; **[Reglas del proyecto]** spec 002, decisión 13. `:assign` ya lee la incidencia con `IncidentService.findByIdForUpdate` antes que nada. Un `:assign` y un `:resolve` (o un comentario) simultáneos sobre la misma incidencia se ejecutan uno detrás de otro:
   - si gana `:resolve`, la incidencia queda `RESOLVED` y `:assign` responde 409 `INVALID_STATUS_TRANSITION`;
   - si gana `:assign`, `:resolve` responde 409 (ya está en `ASSIGNED`).

   Dos `:assign` simultáneos siguen chocando como hoy (409 `ASSIGNMENT_CONFLICT` o `INCIDENT_LOCKED`).
7. **El técnico anterior va en un evento interno de `lifecycle`, no en `IncidentAssigned`.** **[Apuntes]** *Idempotent Consumer*: el aviso sale solo de campos del evento, como en las specs 010 y 015. Decidido en la revisión de la PR #331 (respuesta a la P3 de Javi): el evento público `IncidentAssigned` no cambia, y `AssignmentService` publica en la misma transacción `AssignmentWithdrawn(incidentId, technicianId, occurredAt)`, del subpaquete `lifecycle.notification` (interno del módulo, ADR-0003), solo si la incidencia estaba en `IN_PROGRESS` y el técnico que la tenía empezada no es el designado de la asignación nueva. `occurredAt` es el inicio de la asignación nueva, el mismo de `IncidentAssigned`. Así `search` no ve un dato que no usa.
8. **Avisos: al nuevo y al anterior.** **[Reglas del proyecto]** specs 003, 005, 010 y 015; el aviso al anterior, decidido en la revisión de la PR #331.
   - Al nuevo, sin cambios: al técnico designado, a cada miembro del equipo designado o a todos los técnicos del departamento (specs 010 y 015).
   - Al anterior, nuevo: un aviso "Se te ha retirado la incidencia «<título>»: ya no la tienes asignada", con correo si lo tiene activado (spec 005). Es una excepción a la P-3 de la spec 010 (al departamento anterior no se le avisa): allí nadie había empezado nada; aquí hay una persona con trabajo a medias que tiene que saber que ya no la lleva y debe parar.
   - Clave de idempotencia propia, `AssignmentWithdrawn:<incidentId>:<occurredAt>`, distinta de la de la asignación, para que no la descarte el índice único `(event_key, recipient_id)` si esa persona también recibe el aviso de la asignación nueva (por ejemplo, porque sigue en el departamento y no hay técnico designado).
   - Si el técnico designado en la asignación nueva es el mismo que la tenía empezada, no se publica el evento de retirada: solo recibe el aviso de asignación.
   - El ciudadano recibe, como en todo cambio de estado, el aviso de `IncidentStatusChanged` (estado "asignada").
9. **Auditoría y métrica.** `INCIDENT_ASSIGNED`, como cualquier asignación, con `IN_PROGRESS` como estado de origen y "Técnico anterior: <id>" en el detalle, después del departamento y del técnico o equipo designado (spec 015). La métrica de la spec 014 sube en 1 `to_status="ASSIGNED"` al hacer commit: se guarda un `StatusChange` y se cuenta en el mismo punto (`AssignmentService.recordAssignment`). Sin etiquetas nuevas (la spec 014 excluye el estado de origen).

## Transiciones de `:assign` (cambia la de la spec 002)

| Desde | Hacia | Pasa por `changeStatus` | Qué se guarda | Eventos |
|---|---|---|---|---|
| VALIDATED | ASSIGNED | Sí | `Assignment` nueva y `StatusChange` | `IncidentStatusChanged`, `IncidentAssigned` |
| REOPENED | ASSIGNED | Sí | Cierra la activa, `Assignment` nueva y `StatusChange` | `IncidentStatusChanged`, `IncidentAssigned` |
| ASSIGNED | ASSIGNED | No | Cierra la activa, `Assignment` nueva y `StatusChange` | `IncidentAssigned` |
| **IN_PROGRESS** | **ASSIGNED** | **Sí** | **Cierra la activa (con su técnico), `Assignment` nueva sin técnico y `StatusChange`** | **`IncidentStatusChanged`, `IncidentAssigned` y `AssignmentWithdrawn` (interno)** |

Desde `REPORTED`, `RESOLVED`, `REJECTED` y `CLOSED`, `:assign` sigue respondiendo 409 `INVALID_STATUS_TRANSITION`. Todas las filas publican además `AuditableAction` `INCIDENT_ASSIGNED`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Reasignar en curso**

1. Dado una incidencia en `IN_PROGRESS` empezada por T1 en el departamento A, cuando un `OPERATOR` la asigna al departamento B con motivo, entonces responde 200 con la incidencia en `ASSIGNED`; la asignación de A queda cerrada (`endedAt`) y conserva T1 como `technicianId`; hay una asignación activa de B sin `technicianId`; y se guarda un `StatusChange` `IN_PROGRESS → ASSIGNED` con el operador como actor y el motivo.
2. Dado esa misma incidencia, cuando el operador la reasigna a A con el técnico designado T2 (o con un equipo, spec 015), entonces la asignación activa es de A con T2 (o el equipo) como designado y sin `technicianId`, y solo T2 (o un miembro del equipo) puede hacer `:start` (spec 015, criterios 13 y 14).
3. Dado una incidencia en `IN_PROGRESS`, cuando el operador la reasigna al mismo departamento sin técnico, entonces también vuelve a `ASSIGNED` con una asignación nueva, y cualquier técnico del departamento puede empezarla (spec 010), incluido T1.
4. Dado una incidencia reasignada en curso, cuando se consulta `GET /incidents/{id}/assignments`, entonces aparecen las dos asignaciones, la cerrada con T1 y la nueva sin técnico; y en `GET /incidents/{id}/status-changes` aparece `IN_PROGRESS → ASSIGNED` con su motivo y su actor.
5. Dado cualquier reasignación en curso, cuando se confirma, entonces la incidencia tiene exactamente una asignación activa.

**El técnico anterior**

6. Dado una incidencia reasignada desde `IN_PROGRESS`, cuando T1 llama a `:resolve` con su sesión de antes, entonces responde 409 `INVALID_STATUS_TRANSITION` y no cambia nada.
7. Dado esa incidencia y `TechnicianIncidentAccess.canContribute` (de `incidents/011`), cuando se pregunta por T1, entonces responde `false`, salvo que T1 sea el técnico designado o miembro del equipo designado de la asignación nueva. Si T1 sigue en el departamento y aporta un comentario o un adjunto, la API responde 403 `FORBIDDEN` y no se crea nada (criterio 6 de `incidents/011`).
8. Dado un `:assign` y un `:resolve` de T1 simultáneos sobre la misma incidencia en `IN_PROGRESS`, cuando terminan los dos, entonces uno responde 200 y el otro 409, y la incidencia acaba en `RESOLVED` con la asignación de T1 activa o en `ASSIGNED` con una asignación nueva, nunca a medias.

**Errores**

9. Dado una incidencia en `IN_PROGRESS`, cuando un `TECHNICIAN` (también T1), un `CITIZEN`, un `ADMIN` o un `AUDITOR` (que no hereda permisos, ADR-0021) llama a `:assign`, entonces responde 403 `FORBIDDEN`; sin sesión, 401. Nada cambia.
10. Dado una incidencia en `IN_PROGRESS`, cuando el operador la reasigna sin motivo, con un departamento no válido o con un técnico o equipo que no son del departamento, entonces responde 422 (`VALIDATION_ERROR`, `INVALID_DEPARTMENT`, `INVALID_TECHNICIAN` o `INVALID_TEAM`, spec 015), con el orden de errores de la spec 015 (criterio 9), y la incidencia sigue en `IN_PROGRESS` con la asignación de T1.
11. Dado una incidencia en `REPORTED`, `RESOLVED`, `REJECTED` o `CLOSED`, cuando el operador la asigna, entonces sigue respondiendo 409 `INVALID_STATUS_TRANSITION`.
12. Dado `IncidentStatus`, entonces `IN_PROGRESS.canTransitionTo` es `true` solo para `RESOLVED` y `ASSIGNED`, y el resto de la tabla no cambia. *Unitario, en `incidents`.*
13. Dado que falla el guardado de la asignación nueva, del `StatusChange` o la publicación de la auditoría, cuando ocurre, entonces la incidencia sigue en `IN_PROGRESS`, la asignación de T1 sigue activa y no se publica ningún evento.

**Eventos, avisos, auditoría y métrica**

14. Dado una reasignación en curso confirmada, entonces se publica `IncidentStatusChanged` (`IN_PROGRESS → ASSIGNED`, actor el operador), `IncidentAssigned` con el departamento nuevo y el designado si lo hay, y `AssignmentWithdrawn` con T1 y el mismo `occurredAt`. Dado una asignación desde `VALIDATED`, `REOPENED` o `ASSIGNED`, o una reasignación en curso con T1 como técnico designado, no se publica `AssignmentWithdrawn`.
15. Dado ese `AssignmentWithdrawn` y ese `IncidentAssigned`, cuando se procesan, entonces T1 recibe un aviso de retirada con el título de la incidencia (con correo si lo tiene activado), y los destinatarios de la asignación nueva reciben su aviso como en las specs 010 y 015.
16. Dado esos mismos eventos entregados dos veces, cuando se procesa la segunda vez, entonces ni T1 ni los demás reciben otro aviso ni otro correo.
17. Dado que T1 sigue en el departamento y la reasignación es al departamento sin técnico designado, entonces T1 recibe los dos avisos (retirada y asignación al departamento), uno de cada. Dado que T1 es el técnico designado de la asignación nueva, entonces solo recibe el de asignación.
18. Dado el ciudadano que reportó la incidencia, cuando se procesa `IncidentStatusChanged`, entonces recibe el aviso de cambio a "asignada", como en cualquier cambio de estado.
19. Dado una reasignación en curso, entonces se guarda una entrada de auditoría `INCIDENT_ASSIGNED` con `IN_PROGRESS` como origen, `ASSIGNED` como destino, el motivo y "Técnico anterior: T1" en el detalle.
20. Dado una reasignación en curso que hace commit, entonces `incident.status.changes{to_status="ASSIGNED"}` sube exactamente en 1; si la transacción se deshace (criterio 13), no sube.

**Frontend del operador (Vitest, Testing Library y MSW)**

21. Dado un operador que ve una incidencia en `IN_PROGRESS`, entonces el panel de acciones ofrece "Cambiar prioridad" (principal, como hoy) y "Asignar a un departamento". Lo que ve el técnico no cambia.
22. Dado que el operador abre "Asignar" en una incidencia en `IN_PROGRESS`, entonces el formulario muestra, antes del botón de enviar, el texto "La incidencia está en curso. Al reasignarla vuelve a «asignada» y quien la había empezado deja de poder resolverla." como texto asociado al formulario (`aria-describedby`), y el motivo sigue siendo obligatorio.
23. Dado que el operador envía, cuando la API responde 200, entonces se muestra "Incidencia asignada." y el detalle se recarga con el estado "asignada". Dado un 409 (otro usuario la resolvió antes), entonces se muestra el mensaje de error de la API, el formulario sigue abierto y la pantalla no se rompe.

**General**

24. Tests unitarios (`IncidentStatus`, `AssignmentService`, `NotificationListener`, `LifecycleAudit`), web (`:assign` sobre `IN_PROGRESS`: 200, 401, 403, 409 y 422 con ProblemDetail) e integración con Testcontainers (empezar con T1 → reasignar → `:resolve` de T1 da 409 → `:start` del técnico nuevo da 200 y luego `:resolve` suyo da 200; y el caso concurrente del criterio 8). Después, `ModularityTests`, `OpenApiContractTest` y `./mvnw -B verify` en verde; en el frontend, `npm run lint`, `npm run build` y `npm test`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:assign` | OPERATOR | `AssignRequest` (spec 015) | 200 `IncidentResponse` | Los de la spec 015. 409 `INVALID_STATUS_TRANSITION` ya no sale para `IN_PROGRESS` |
| POST | `/api/v1/incidents/{id}:resolve` | TECHNICIAN | Sin cambios | Sin cambios | Sin cambios: tras una reasignación, el técnico anterior recibe 409 |

- Rutas, DTO y códigos de error no cambian. Cambia la descripción de `:assign` en `AssignmentController` ("desde `VALIDATED`, `REOPENED`, `ASSIGNED` o `IN_PROGRESS`"), así que se regenera `docs/api/openapi.json` (spec `identity/007`).
- `AssignmentResponse` no cambia: la asignación cerrada ya expone `technicianId` y `endedAt`.

## Eventos (ADR-0004)

- Publica, nuevo e interno de `lifecycle` (subpaquete `lifecycle.notification`, no es API pública):

  ```java
  /** Al técnico que había empezado la incidencia se le ha retirado al reasignarla desde IN_PROGRESS (spec 018). */
  public record AssignmentWithdrawn(Long incidentId, Long technicianId, Instant occurredAt) {}
  ```

- Publica, sin cambios de firma: `IncidentAssigned` (spec 015), `IncidentStatusChanged` (ahora también `IN_PROGRESS → ASSIGNED`) y `AuditableAction` `INCIDENT_ASSIGNED`.
- Consume, nuevo: `AssignmentWithdrawn` en `NotificationListener`, con el aviso de retirada de la decisión 8. Mensaje nuevo en `NotificationMessages` y clave nueva en `EventKeys`.
- Consumidores de `IncidentStatusChanged` fuera de `lifecycle`: en `develop` no hay ninguno. Cuando `search` lo consuma para el panel (DD-006), tiene que admitir `IN_PROGRESS → ASSIGNED`; los dos estados están en `inResolution`.

## Datos (ADR-0005)

Ninguna tabla ni columna nueva. `assignments` ya guarda el técnico de la asignación cerrada, y `notifications` el aviso nuevo con su índice único `(event_key, recipient_id)`.

## Impacto en otros módulos

- **incidents (Fernando):**
  - `IncidentStatus.canTransitionTo`: `IN_PROGRESS → ASSIGNED` (decisión 2), con su test. Es código de P2: se declara aquí para que lo revise Fernando (`AGENTS.md`, "Trabaja dentro de tu bloque").
  - Regla de aportar (`incidents/011`, criterio 6): no cambia; la reasignación solo cambia la asignación vigente que lee `TechnicianIncidentAccess`.
- **lifecycle/015 (#317):** esta spec **depende de la #317** (técnico o equipo designado en `:assign`, `IncidentAssigned` con cinco campos, `INVALID_TECHNICIAN` e `INVALID_TEAM`). **Su código va después de que entre la #317 en `develop`.** Si la #317 cambiara su contrato, esta spec se revisa antes de su plan.
- **search (Javi y Juanjo):** ninguno en los eventos: `IncidentAssigned` no cambia y el evento de retirada es interno de `lifecycle` (decisión 7). La bandeja y el mapa leen la asignación vigente (ADR-0019), así que la incidencia pasa sola al departamento nuevo. Lo revisa Javi.
- **identity (Ignacio):** ninguno. Se usan las mismas consultas de `UserDirectory` que en las specs 010 y 015.
- **frontend (`availableActions.ts`, `AssignForm` y `StaffActionPanel`, de `lifecycle`, spec `frontend/002`):** criterios 21 a 23.
- **`scripts/demo-data` y `scripts/volume-data`:** no cambian.

## Supuestos

- `[CONFIRMADO]` D-L7 propone `IN_PROGRESS → ASSIGNED` en `canTransitionTo`, y la #226 pide volver a `ASSIGNED` (decisión 1).
- `[CONFIRMADO]` Tras `:start` solo aporta el técnico que empezó la asignación vigente, y una reasignación se aplica en la siguiente petición (`incidents/011`, criterio 6; Fernando en la #317, Q-4 de la spec 015).
- `[CONFIRMADO]` `:assign` lee la incidencia con `findByIdForUpdate` antes que nada (spec 002, decisión 13; código en `AssignmentService`).
- `[CONFIRMADO]` En `develop` ningún módulo fuera de `lifecycle` consume `IncidentStatusChanged` ni `IncidentAssigned`.
- `[CONFIRMADO]` **Depende de la #317 (lifecycle/015):** el contrato de `:assign` y la firma de `IncidentAssigned` parten de los de la 015, que ya está en `develop`.
- `[CONFIRMADO]` `TechnicianIncidentAccess.canContribute` (paso 2 del plan de `incidents/011`, #192) todavía no está en `develop`: el criterio 7 pasa a la PR que la implemente, que ya lee la asignación vigente, y aquí solo se prueba el `:resolve` (criterio 6).
- `[INFERIDO]` El aviso de retirada se envía aunque T1 ya no pertenezca al departamento: es una persona con trabajo a medias, no un permiso.

## Preguntas abiertas

Ninguna. Las preguntas 1 (aviso al técnico anterior: sí se le avisa), 2 (reasignarla al mismo técnico: se permite) y 3 (el técnico anterior no va en `IncidentAssigned`, sino en un evento interno de `lifecycle`) están resueltas en las decisiones 8, 3 y 7.

## Deuda técnica

Se actualiza `docs/specs/lifecycle/deuda-tecnica.md` en la PR del build:

- **D-L7: cerrada** con esta spec: `:assign` acepta `IN_PROGRESS`, que vuelve a `ASSIGNED`.
- Ninguna entrada nueva.
