---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF09, RF12]
autor: Jose Javier
fecha: 2026-10-16
---

# 001 · Cambios de estado de una incidencia

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia la decisión 5 y el contrato del historial. Cada rol ve solo lo que le toca, el auditor recibe 403, la respuesta lleva `actor` en vez de `actorId` y los estados son un enumerado. Lo demás de esta spec no cambia.

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) cambia las decisiones 3 y 8a, la tabla de transiciones y el contrato de `:close`. Una asignada también se puede rechazar si nunca se resolvió, el técnico puede devolver la que empezó (`:return`) y cerrar exige un motivo.

## Objetivo

Gestionar las transiciones del ciclo de vida de una `Incident` (validar, rechazar, solicitar información, avanzar hasta el cierre) dejando cada cambio auditado: quién lo hizo, cuándo y por qué (RF09, RF12).

## Alcance

- Incluye:
    - Todas las transiciones manuales de `IncidentStatus` definidas abajo.
    - El registro `StatusChange`: entidad propia de `lifecycle`, append-only (nunca se modifica ni se borra una fila).
    - La acción "solicitar información" de RF09.
- Fuera de alcance (specs separadas, después):
    - `Assignment` (RF11) — spec 002 (#30): `:assign` del operador con departamento y motivo, la reasignación y el técnico que acepta el trabajo.
    - `Notification` (RF14).
    - Cierre automático por plazo — spec 006 (ver "Decisiones de diseño", punto 4).

## Decisiones de diseño

1. **`REOPENED` sin salida en el diagrama del enunciado:** se añade `REOPENED → ASSIGNED` (se reasigna directamente, sin pasar otra vez por validación).
2. **"Solicitar información" (RF09) no añade estado nuevo:** `IncidentStatus` no gana ningún valor nuevo para esto (es de P2). Se registra como una fila de `StatusChange` con `fromStatus == toStatus == REPORTED` y el motivo de la solicitud. Tras la spec incidents/002 se aclaró el alcance: el enum no gana valores, pero `canTransitionTo()` sí puede cambiar, porque es lógica de validación de P2 y no un estado nuevo. El contenido de la respuesta del ciudadano se gestiona vía comentarios/adjuntos (RF13, de P2), no aquí.
3. **Rechazo tras `VALIDATED`:** `docs/rf.md` (fuente oficial) permite rechazar tras `REPORTED` o `VALIDATED` (p. ej. duplicado detectado en validación). Se añade `VALIDATED → REJECTED`, corrigiendo el diagrama simplificado del enunciado.
4. **Cierre por plazo:** pasa a su propia spec, la 006. En esta spec `CLOSED` se alcanza con `:close` del operador, que se mantiene cuando llegue la 006.
5. **Visibilidad del historial y transiciones de `TECHNICIAN` (cierre de las preguntas abiertas iniciales):**
   - El historial completo de `StatusChange` lo ve quien reportó la incidencia (`CITIZEN`, solo el suyo), más `OPERATOR`, `TECHNICIAN` y `ADMIN` sin restricción. `ADMIN` lo necesita para la auditoría, pero no hace ninguna transición: según el enunciado gestiona usuarios, roles y catálogos.
   - `ASSIGNED → IN_PROGRESS` (`:start`): cualquier `TECHNICIAN`. Quien la acepta queda guardado como técnico de la asignación activa (spec 002). `IN_PROGRESS → RESOLVED` (`:resolve`): solo ese técnico; otro `TECHNICIAN` recibe 403 `FORBIDDEN`. La comprobación llegó con la spec 002, porque necesita `Assignment`. En la v1 los técnicos no tienen departamento, así que cualquiera acepta cualquier trabajo (deuda D-L5).
6. **Validar lleva motivo, como rechazar y solicitar información:** RF09 pide "dejando motivo" en las tres acciones.
7. **Resolver lleva una nota de resolución obligatoria:** es el dato asociado de esa transición (RF12) y documenta la actuación. Se guarda en `reason`, sin columna nueva. Cierra la D-19 de `incidents`.
8a. **El progreso del técnico se documenta con comentarios (RF13, de P2):** entre `:start` y `:resolve` no hay estados ni acciones intermedias.
8b. **Reasignar solo desde `ASSIGNED`:** el `OPERATOR` puede hacer `:assign` sobre una incidencia en `ASSIGNED`. Queda un `StatusChange` `ASSIGNED → ASSIGNED`, que no pasa por `changeStatus`, igual que "solicitar información". Crear una asignación cierra la que estaba activa. Una incidencia en `IN_PROGRESS` no se puede reasignar (deuda D-L7). El detalle va en la spec 002. *Actualizado por la spec 018: `IN_PROGRESS` también se reasigna y vuelve a `ASSIGNED` por `changeStatus`; D-L7 cerrada.*

## Transiciones permitidas

| Desde | Hacia | Rol | Motivo obligatorio |
|---|---|---|---|
| REPORTED | VALIDATED | OPERATOR | Sí |
| REPORTED | REJECTED | OPERATOR | Sí |
| REPORTED | REPORTED | OPERATOR | Sí ("solicita información") |
| VALIDATED | REJECTED | OPERATOR | Sí |
| VALIDATED | ASSIGNED | OPERATOR (`:assign`, spec 002) | Sí |
| ASSIGNED | ASSIGNED | OPERATOR (`:assign`, reasignar; spec 002) | Sí |
| ASSIGNED | IN_PROGRESS | TECHNICIAN | No |
| IN_PROGRESS | RESOLVED | TECHNICIAN que la aceptó (spec 002) | Sí (nota de resolución) |
| RESOLVED | CLOSED | OPERATOR | No |
| RESOLVED | REOPENED | CITIZEN u OPERATOR | Sí |
| REOPENED | ASSIGNED | OPERATOR (`:assign`, spec 002) | Sí |

Cualquier transición no listada arriba devuelve **409** con `code: INVALID_STATUS_TRANSITION`.

## Criterios de aceptación

1. Dado una incidencia en `REPORTED`, cuando un `OPERATOR` la valida con motivo, entonces pasa a `VALIDATED` y se crea un `StatusChange` con `actorId`, `fromStatus=REPORTED`, `toStatus=VALIDATED` y el motivo en `reason`.
2. Dado una incidencia en `REPORTED`, cuando un `OPERATOR` la valida o la rechaza sin motivo, entonces responde **422** `VALIDATION_ERROR` (el motivo es obligatorio) y no se crea `StatusChange`.
3. Dado una incidencia en `VALIDATED`, cuando un `OPERATOR` la rechaza con motivo, entonces pasa a `REJECTED` y queda registrado el `StatusChange`.
4. Dado una incidencia en `RESOLVED`, cuando se intenta pasar directamente a `IN_PROGRESS`, entonces responde **409** `INVALID_STATUS_TRANSITION` y el estado no cambia.
5. Dado una incidencia en `REPORTED`, cuando un `OPERATOR` solicita información con motivo, entonces se crea un `StatusChange` con `fromStatus=toStatus=REPORTED` y el estado de la incidencia no cambia.
6. Dado el historial de una incidencia, cuando se consulta, entonces se devuelve del cambio más reciente al más antiguo, como el resto de listados de la API, y ninguna fila puede editarse ni borrarse (sin endpoint de `PUT`/`DELETE` sobre `StatusChange`).
7. Dado una incidencia en `IN_PROGRESS`, cuando un `TECHNICIAN` la resuelve sin nota de resolución, entonces responde **422** `VALIDATION_ERROR` y no se crea `StatusChange`; con nota, pasa a `RESOLVED` y la nota queda en `reason`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:validate` | OPERATOR | `StatusChangeRequest` (`reason` obligatorio, hasta 2000 caracteres) | 200 `IncidentResponse` | 404, 409 `INVALID_STATUS_TRANSITION` o `INCIDENT_LOCKED`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/incidents/{id}:reject` | OPERATOR | `StatusChangeRequest` (`reason` obligatorio, hasta 2000 caracteres) | 200 `IncidentResponse` | 404, 409, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/incidents/{id}:request-info` | OPERATOR | `StatusChangeRequest` (`reason` obligatorio, hasta 2000 caracteres) | 200 `IncidentResponse` | 404, 409, 422 |
| POST | `/api/v1/incidents/{id}:start` | TECHNICIAN | — | 200 `IncidentResponse` | 404, 409 |
| POST | `/api/v1/incidents/{id}:resolve` | TECHNICIAN (solo el que la aceptó con `:start`, spec 002) | `StatusChangeRequest` (`reason` obligatorio: la nota de resolución, hasta 2000 caracteres) | 200 `IncidentResponse` | 403 `FORBIDDEN` si no es el técnico que la aceptó, 404, 409, 422 |
| POST | `/api/v1/incidents/{id}:close` | OPERATOR | — | 200 `IncidentResponse` | 404, 409 |
| POST | `/api/v1/incidents/{id}:reopen` | CITIZEN, OPERATOR | `StatusChangeRequest` (`reason` obligatorio, hasta 2000 caracteres) | 200 `IncidentResponse` | 404, 409, 422 |
| GET | `/api/v1/incidents/{id}/status-changes` | OPERATOR, TECHNICIAN, ADMIN, CITIZEN (solo el suyo) | — | 200 `CursorPage<StatusChangeResponse>` | 404 |

Todas las rutas responden 401 sin sesión, y las que restringen el rol, 403 `FORBIDDEN` si el rol no corresponde; el historial lo pueden consultar los cuatro roles, así que no responde 403 (a un `CITIZEN` que no es dueño de la incidencia le responde 404). Todas responden 400 `MALFORMED_REQUEST` (ADR-0008) si el `{id}` o `pageSize` no es un número, o si el cuerpo de las que lo llevan falta o no es JSON válido. Las acciones (`POST`) responden 409 `INVALID_STATUS_TRANSITION` si la transición no está permitida y 409 `INCIDENT_LOCKED` si se agota la espera del bloqueo de la incidencia; el historial, además, 400 `INVALID_PAGE_TOKEN` y 422 si `pageSize` no está entre 1 y 100.

`POST /api/v1/incidents/{id}:assign` (`OPERATOR`, con `departmentId` y `reason` obligatorios) lo define la spec 002 (#30), con sus errores.

```java
record StatusChangeRequest(String reason) {}   // reason obligatorio, hasta 2000 caracteres; en :resolve, la nota de resolución
record StatusChangeResponse(Long id, Long incidentId, Long actorId, String fromStatus, String toStatus, String reason, Instant createdAt) {}
```

## Eventos (ADR-0004)

- Publica: `IncidentStatusChanged(incidentId, fromStatus, toStatus, actorId, occurredAt)` tras cada transición real (no se publica en el caso `fromStatus == toStatus` de "solicitar información").
- Publica: `InformationRequested(incidentId, actorId, reason, occurredAt)` al solicitar información (spec 003).
- Publica: `shared.AuditableAction` en cada acción, para el registro de auditoría (RF18, spec 002, decisión 14).
- Consume: ninguno en esta spec.

## Datos (ADR-0005)

Tabla nueva `status_changes`: `id`, `incident_id` (FK lógica, sin `@ManyToOne` a `Incident` — referencia por id según la regla de propiedad entre bloques), `actor_id` (sin FK: entre módulos se referencia por id, ADR-0003; nulo solo en las acciones del sistema, desde la spec 006 y la migración `V202610301600__lifecycle_allow_system_actor.sql`), `from_status`, `to_status`, `reason` (nullable, hasta 2000 caracteres, el mismo límite que los comentarios de `incidents`), `created_at`. Sin `updated_at`: la tabla es append-only. `StatusChange` no guarda departamento, técnico ni prioridad: están en `Assignment` (spec 002), `PriorityChange` (spec 004) y en el detalle de la auditoría.

La tabla se crea con una migración Flyway nueva, `V202610281700__lifecycle_create_status_changes.sql` (ADR-0005, implantado en la spec `identity/001`): con `ddl-auto: validate`, sin ella la aplicación no arranca.

## Impacto en otros módulos

- **P2 (incidents):** `lifecycle` cambia el estado con `IncidentService.changeStatus(incidentId, target)`, que comprueba la transición (`IncidentStatus.canTransitionTo`) y devuelve `IncidentStatusTransition(fromStatus, incident)`. Lanza `IncidentNotFoundException` o `InvalidStatusTransitionException` (`INVALID_STATUS_TRANSITION`, 409 en ProblemDetail con el manejador de shared, PR #57). `lifecycle` no modifica `Incident` ni usa su repositorio, y "solicitar información" no llama a `changeStatus` (spec `incidents/002`). La reasignación (`ASSIGNED → ASSIGNED`, spec 002) tampoco: `IncidentStatus.canTransitionTo` no cambia.
- **P1 (identity):** `actor_id` sale de `CurrentUserService.currentUserId()` (login con JWT, PR #65) y los roles, de `currentUserRoles()` (PR #66). El rol de cada acción se exige con `requireAnyRole(...)` y el 403 es el común, `identity.ForbiddenException` (PR #89, #42). Sin FK a `users`: entre módulos se referencia por id (ADR-0003).
- **P4 (search):** ninguno directo; podrá filtrar incidencias por estado usando el campo ya existente en `Incident`.

## Supuestos

- `[CONFIRMADO]` Las transiciones permitidas las decide `IncidentStatus.canTransitionTo` de P2 (spec `incidents/002`); `lifecycle` solo añade el rol de cada acción y si el motivo es obligatorio.
- `[CONFIRMADO]` El actor sale del token con `CurrentUserService.currentUserId()` (spec `identity/003`).

## Preguntas abiertas

Ninguna. Las preguntas iniciales se cerraron en la decisión 5.
