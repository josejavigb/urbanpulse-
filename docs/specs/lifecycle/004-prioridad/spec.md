---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF10]
autor: Jose Javier
fecha: 2026-10-29
---

# 004 · Prioridad manual de una incidencia

Issue: #58 · Toca `incidents` (P2): lo revisa su dueño en esta PR

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia la decisión 6, el criterio 7 y `PriorityChangeResponse`. El técnico ve solo el último cambio de prioridad, y la respuesta lleva `actor` en vez de `actorId`. Lo demás de esta spec no cambia.

## Objetivo

Que un operador pueda fijar y cambiar la prioridad de una incidencia, dejando siempre constancia de quién la cambió, cuándo y por qué (RF10). La prioridad asistida por un modelo queda fuera de la v1 (RF20).

## Por qué hace falta ahora

RF10 pide fijar la prioridad y conservar su justificación. Hoy hay dos huecos:

1. **No hay forma de cambiarla:** `Incident.priority` existe como texto libre, y nadie la rellena ni la valida.
2. **No hay dónde guardar el motivo:** sin justificación, el cambio no es trazable.

Además, el filtro por prioridad del personal (RF07, P4) necesita unos valores cerrados, no texto libre.

## Alcance

- Incluye:
  - Cuatro niveles de prioridad: `LOW`, `MEDIUM`, `HIGH` y `URGENT`.
  - La acción `:set-priority`, solo para `OPERATOR`, con motivo obligatorio.
  - La entidad `PriorityChange` y la tabla `priority_changes`: historial de cambios con su justificación.
  - Consultar el historial de prioridad de una incidencia (solo el personal).
  - Registro en la auditoría (RF18) con `shared.AuditableAction`.
  - En `incidents`: el enum `IncidentPriority`, `IncidentService.changePriority` y el paso de la columna `priority` de texto libre a esos cuatro valores.
- Fuera de alcance:
  - Prioridad asistida o sugerida por un modelo (RF20, fuera de la v1).
  - Avisar de los cambios de prioridad al ciudadano: son valoraciones internas del personal (spec `lifecycle/003`).
  - Una prioridad por defecto al crear la incidencia.
  - Evento de dominio `PriorityChanged`: nadie lo escucharía hoy. La auditoría usa `AuditableAction`.
  - Que `IncidentSummary` (la lista "mis incidencias" del ciudadano) lleve la prioridad: no la necesita. El listado del personal (RF07, P4) define su propio resumen cuando se construya.
  - Código del frontend.

## Decisiones de diseño

1. **Cuatro niveles.** En incidencias municipales hace falta distinguir lo urgente (por ejemplo, un peligro en la vía) de lo simplemente prioritario.
2. **Sin prioridad hasta que un operador la fija.** Al crear la incidencia, `priority` queda vacía (`null`): nadie la ha valorado todavía. No cambia cómo se crean las incidencias.
3. **Solo `OPERATOR`.** Según el enunciado, el operador "valida, rechaza, clasifica, prioriza y asigna". `TECHNICIAN` y `ADMIN` no la fijan (`ADMIN` no hereda los permisos de otros roles, spec `identity/005`).
4. **En cualquier estado salvo los finales** (`REJECTED` y `CLOSED`, `IncidentStatus.isFinal()`). Así se puede marcar algo como urgente antes de validarlo.
5. **Fijar la misma prioridad que ya tiene se rechaza** con 409. El historial solo guarda cambios reales.
6. **El historial lo ve solo el personal** (`OPERATOR`, `TECHNICIAN` y `ADMIN`). El ciudadano ve la prioridad actual en su incidencia, pero las justificaciones son valoraciones internas.
7. **Las reglas de la incidencia se quedan en `incidents`.** `IncidentService.changePriority` comprueba dos cosas: que la incidencia no esté en un estado final y que la prioridad cambie. Es lo mismo que hace `CommentService.add` al comprobar el estado antes de comentar. Devuelve la prioridad anterior junto con la incidencia, igual que `changeStatus` devuelve el estado anterior en `IncidentStatusTransition`. Por su parte, `lifecycle` exige el rol, valida el motivo y guarda el `PriorityChange`. `changePriority` lee la incidencia con el mismo bloqueo de fila que `changeStatus` (#114, spec `incidents/007`). Así, dos cambios de prioridad simultáneos se ejecutan uno detrás de otro, y el segundo lee la prioridad ya confirmada.
8. **Cambio, historial y auditoría en una sola transacción.** La abre `lifecycle`, y `IncidentService.changePriority` se une a ella (`REQUIRED`), así que el bloqueo de fila dura hasta que se confirma o se deshace. Si falla el guardado del `PriorityChange`, la prioridad no cambia.
9. **Auditoría con `shared.AuditableAction`** (spec `identity/008`), publicada por `lifecycle` dentro de la transacción y solo si la prioridad cambia: acción `INCIDENT_PRIORITY_CHANGED`, tipo `INCIDENT`, el id de la incidencia y un detalle legible ("sin prioridad → HIGH", "MEDIUM → URGENT"). El motivo no va en el detalle: ya está en `priority_changes`.
10. **Orden de los errores** (el mismo que siguen las acciones de la spec `lifecycle/001`): 422 o 400 → 401 → 403 → 404 → 409. Dentro de los 409, el estado final se comprueba antes que la prioridad repetida.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado una incidencia sin prioridad y no final, cuando un `OPERATOR` fija `HIGH` con un motivo, entonces la incidencia queda con `HIGH` y se crea un `PriorityChange` con `actorId`, `oldPriority` vacía, `newPriority = HIGH` y el motivo.
2. Dado una incidencia con `MEDIUM`, cuando un `OPERATOR` la cambia a `URGENT` con un motivo, entonces queda con `URGENT` y el `PriorityChange` guarda `MEDIUM → URGENT`.
3. Dado una petición sin motivo, con un motivo en blanco, con más de 2000 caracteres o sin prioridad, cuando se envía, entonces responde 422 `VALIDATION_ERROR` y nada cambia. Con un valor de prioridad que no existe, responde 400 `MALFORMED_REQUEST`.
4. Dado una incidencia con `HIGH`, cuando un `OPERATOR` intenta fijar `HIGH` otra vez, entonces responde 409 `PRIORITY_UNCHANGED` y no se guarda nada.
5. Dado una incidencia en `REJECTED` o `CLOSED`, cuando un `OPERATOR` intenta fijar la prioridad, entonces responde 409 `INCIDENT_NOT_ACCEPTING_PRIORITY` y no se guarda nada, aunque la prioridad pedida sea la misma que ya tiene.
6. Dado un usuario sin sesión, cuando fija la prioridad, entonces responde 401. Dado un `CITIZEN`, un `TECHNICIAN` o un `ADMIN`, cuando fija la prioridad, entonces responde 403 `FORBIDDEN`. En los dos casos nada cambia. Dado una incidencia que no existe, cuando un `OPERATOR` fija su prioridad, entonces responde 404.
7. Dado el historial de prioridad de una incidencia, cuando lo consulta un `OPERATOR`, un `TECHNICIAN` o un `ADMIN`, entonces lo recibe del cambio más reciente al más antiguo, paginado por cursor. Un `CITIZEN` recibe 403, y una incidencia que no existe, 404.
8. Dado que falla el guardado del `PriorityChange`, cuando ocurre, entonces la prioridad de la incidencia no cambia.
9. Dado un cambio de prioridad, cuando se confirma, entonces se publica una `AuditableAction` `INCIDENT_PRIORITY_CHANGED` con el actor y el detalle del cambio. Si el cambio se rechaza (409, 422), no se publica nada.
10. Dado una incidencia recién creada, cuando se consulta, entonces su prioridad está vacía.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:set-priority` | `OPERATOR` | `SetPriorityRequest` | 200 `IncidentResponse` | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 404, 409 `PRIORITY_UNCHANGED`, `INCIDENT_NOT_ACCEPTING_PRIORITY` o `INCIDENT_LOCKED`, 422 `VALIDATION_ERROR` |
| GET | `/api/v1/incidents/{id}/priority-changes?pageSize=&pageToken=` | `OPERATOR`, `TECHNICIAN`, `ADMIN` | — | 200 `CursorPage<PriorityChangeResponse>` | 400 `INVALID_PAGE_TOKEN`, 401, 403 `FORBIDDEN`, 404, 422 `VALIDATION_ERROR` |

`pageSize` de 1 a 100, 20 por defecto, como el resto de listados.

Las dos rutas responden 400 `MALFORMED_REQUEST` (ADR-0008) si el `{id}` o `pageSize` no es un número, o si el cuerpo de `:set-priority` falta, no es JSON válido o trae una prioridad que no existe.

409 `INCIDENT_LOCKED` responde si otra operación tiene la incidencia bloqueada más de 3 s (spec `incidents/007`).

```java
// lifecycle.web
public record SetPriorityRequest(@NotNull IncidentPriority priority,
                                 @NotBlank @Size(max = 2000) String reason) {}

// lifecycle (paquete raíz)
public record PriorityChangeResponse(Long id, Long incidentId, Long actorId, IncidentPriority oldPriority,
                                     IncidentPriority newPriority, String reason, Instant createdAt) {}
```

`IncidentResponse.priority` pasa de `String` a `IncidentPriority`. En el JSON sigue siendo un texto (`"HIGH"`) o `null`, pero **el esquema OpenAPI pasa a ser un enum**: hay que regenerar `docs/api/openapi.json`.

## Eventos (ADR-0004)

- Publica: `shared.AuditableAction` (decisión 9), dentro de la transacción. Ningún evento de dominio.
- Consume: ninguno.

## Datos (ADR-0005)

- **`lifecycle`**, migración nueva `V202610301510__lifecycle_create_priority_changes.sql`, tabla `priority_changes`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `id` | `bigint generated by default as identity` | PK |
| `incident_id` | `bigint` | no nula, sin FK (ADR-0003) |
| `actor_id` | `bigint` | no nula, sin FK |
| `old_priority` | `varchar(20)` | nula; `CHECK` de los cuatro valores |
| `new_priority` | `varchar(20)` | no nula; `CHECK` de los cuatro valores |
| `reason` | `varchar(2000)` | no nula |
| `created_at` | `timestamp(6) with time zone` | no nula |

  Índice `(incident_id, created_at desc, id desc)`. Solo se añaden filas.
- **`incidents`**, migración nueva `V202610301500__incidents_priority_as_enum.sql`: la columna `priority` pasa de `varchar(255)` libre a `varchar(20)` con el `CHECK` `incidents_priority_check` de los cuatro valores. Antes del cambio, se pone a `null` cualquier valor que no sea uno de los cuatro (hoy ninguna incidencia tiene prioridad). En la entidad, `@Enumerated(EnumType.STRING)` y `@Column(length = 20)`.

## Impacto en otros módulos

- **P2 (`incidents`):** lo hace P3, declarado en el plan, y `@fernan92005` lo revisa y lo aprueba en esta PR.
  - El enum `IncidentPriority` en el paquete raíz.
  - `Incident.changePriority(priority, changedAt)`: guarda el valor nuevo y actualiza `updatedAt`, como `changeStatus`.
  - `IncidentService.changePriority(Long incidentId, IncidentPriority priority)` → `IncidentPriorityChange(IncidentPriority oldPriority, IncidentResponse incident)`, en el paquete raíz y con el bloqueo de fila de `changeStatus`: 404 si no existe, 409 `INCIDENT_NOT_ACCEPTING_PRIORITY` si está en un estado final y 409 `PRIORITY_UNCHANGED` si no cambia, con dos excepciones nuevas que extienden `DomainException`.
  - `IncidentResponse.priority` como `IncidentPriority`.
  - La migración de la columna `priority`.
  - Los tests de `incidents` que comprueben `priority` se ajustan al tipo nuevo, sin cambiar lo que comprueban.
  - Las specs `incidents/001` y `incidents/003` documentan `String priority`: quedan como estaban (ya implementadas) y esta spec es la que cambia el tipo.
- **P1 (`identity`):** `requireAnyRole(Role.OPERATOR)` para fijar y `requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN)` para el historial (spec `identity/005`). El actor sale de `currentUserId()`. `identity` guarda la auditoría que recibe como `AuditableAction` (spec `identity/008`), sin cambios.
- **P4 (`search`):** el filtro por prioridad de RF07 podrá usar los cuatro valores de `IncidentPriority`.

## Supuestos

1. `[CONFIRMADO]` En la v1 solo hay prioridad manual (`.agents/context/domain.md`).
2. `[CONFIRMADO]` Hoy ninguna incidencia tiene prioridad: la columna existe, pero nadie la rellena.
3. `[CONFIRMADO]` `requireAnyRole` (spec `identity/005`) y `AuditableAction` (spec `identity/008`) ya están en `develop`.
4. `[INFERIDO]` Si P4 necesita la prioridad en su listado del personal, la lee de `IncidentResponse` o de un resumen propio, sin cambiar `IncidentSummary`.

## Deuda técnica que introduce esta spec

Ninguna. La D-L14 que se preveía (lectura sin bloqueo) no se abre: `changePriority` usa el bloqueo de fila de la #114 (decisión 7).

## Preguntas abiertas

Ninguna.
