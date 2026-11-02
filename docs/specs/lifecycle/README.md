# Módulo `lifecycle` (P3)

Ciclo de vida de una incidencia después de crearla: validarla o rechazarla, asignarla a un departamento, fijar su prioridad, que un técnico la resuelva, cerrarla (a mano o por plazo) y avisar a las personas afectadas, en la app y por correo. Cubre RF09, RF10, RF11, RF12 y RF14.

- Código: `src/main/java/com/urbanpulse/backend/lifecycle/`. La API pública es el paquete raíz; `domain`, `notification`, `web` y `config` son internos (ADR-0003).
- Tests: `src/test/java/com/urbanpulse/backend/lifecycle/`.
- Cliente web: `frontend/src/features/lifecycle/`.

Este documento resume lo que ya está implementado. El detalle y las decisiones están en cada spec; si este resumen y el código discrepan, manda el código.

## Specs

| Spec | Qué añade | RF | Issue |
|---|---|---|---|
| [001 · Cambios de estado](001-cambios-de-estado/spec.md) | Validar, rechazar, pedir información, empezar, resolver, cerrar, reabrir y el historial de estados | RF09, RF12 | #27 |
| [002 · Asignación](002-asignacion/spec.md) | Asignar y reasignar a un departamento, el técnico que acepta y el historial de asignaciones | RF11 | #30 |
| [003 · Notificaciones](003-notificaciones/spec.md) | Avisos en la app | RF14 | #32 |
| [004 · Prioridad](004-prioridad/spec.md) | Prioridad manual con motivo y su historial | RF10 | #58 |
| [005 · Correo](005-correo/spec.md) | El correo como segundo canal de avisos (ADR-0013) | RF14 | #105 |
| [006 · Cierre por plazo](006-cierre-por-plazo/spec.md) | Cierre automático de las incidencias resueltas | RF12 | #104 |
| [frontend/002 · Acciones del personal](../frontend/002-acciones-del-personal/spec.md) | Panel de acciones del personal y "Reabrir" del ciudadano | RF09–RF12 | #129 |
| [frontend/003 · Pantalla de avisos](../frontend/003-pantalla-de-avisos/spec.md) | Pantalla de avisos y conmutador del correo | RF14 | #130 |

Todas están en `estado: implementada`.

## Trazabilidad

La relación de cada criterio con sus tests (clase y método) está en la "Verificación final" de cada plan; aquí no se repite.

| RF | Spec y criterios | Issue | PR | Plan (criterio → test) | Clases principales | Endpoints |
|---|---|---|---|---|---|---|
| RF09 | [001](001-cambios-de-estado/spec.md) (1–7); [frontend/002](../frontend/002-acciones-del-personal/spec.md) (1–7) | #27; #129 | Spec #5, plan #86, revisión #96; código #97, #98 y #106; cliente #131 | [001](001-cambios-de-estado/plan.md#verificación-final); [frontend/002](../frontend/002-acciones-del-personal/plan.md#verificación-final) | `StatusChangeService`, `LifecycleAction`, `IncidentLifecycleController`; `StaffActionPanel` | `:validate`, `:reject`, `:request-info`, `GET …/status-changes` |
| RF10 | [004](004-prioridad/spec.md) (1–10); [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #58; #129 | Spec #109; código #120; cliente #131 | [004](004-prioridad/plan.md#verificación-final); [frontend/002](../frontend/002-acciones-del-personal/plan.md#verificación-final) | `PriorityService`, `PriorityController`, `PriorityChange`; `PriorityForm` | `:set-priority`, `GET …/priority-changes` |
| RF11 | [002](002-asignacion/spec.md) (1–17); [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #30; #129 | Spec #100; código #119; cliente #131 | [002](002-asignacion/plan.md#verificación-final); [frontend/002](../frontend/002-acciones-del-personal/plan.md#verificación-final) | `AssignmentService`, `AssignmentController`, `Assignment`; `AssignForm` | `:assign`, `GET …/assignments` |
| RF12 | [001](001-cambios-de-estado/spec.md) (1–7); [006](006-cierre-por-plazo/spec.md) (1–11); [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #27, #104; #129 | 001, como en RF09; 006: spec #110, código #124; cliente #131 | [001](001-cambios-de-estado/plan.md#verificación-final); [006](006-cierre-por-plazo/plan.md#verificación-final); [frontend/002](../frontend/002-acciones-del-personal/plan.md#verificación-final) | `StatusChangeService`, `AutoCloseTask`; `StaffActionPanel`, `ReopenAction` | `:start`, `:resolve`, `:close`, `:reopen`, `GET …/status-changes` |
| RF14 | [003](003-notificaciones/spec.md) (1–7); [005](005-correo/spec.md) (1–7); [frontend/003](../frontend/003-pantalla-de-avisos/spec.md) (1–7) | #32, #105; #130 | 003: spec #87, revisión #99, código #107; 005: spec #108, código #127; cliente #133 | [003](003-notificaciones/plan.md#verificación-final); [005](005-correo/plan.md#verificación-final); [frontend/003](../frontend/003-pantalla-de-avisos/plan.md#verificación-final) | `NotificationListener`, `NotificationService`, `NotificationPreferenceService`, `EmailNotificationListener`; `NotificationsPage` | `GET /api/v1/notifications`, `POST …/{id}:read`, `GET` y `PUT /api/v1/notification-preferences` |

Las PR de spec (#5, #87, #100, #108, #109 y #110) solo traen documentación; las de código son las que cierran el issue con `Closes`. El ADR-0013 (correo) se aceptó en la #122.

## Ciclo de vida

```mermaid
stateDiagram-v2
    [*] --> REPORTED: el ciudadano la crea
    REPORTED --> VALIDATED: validar
    REPORTED --> REJECTED: rechazar
    REPORTED --> REPORTED: pedir información
    VALIDATED --> ASSIGNED: asignar a un departamento
    VALIDATED --> REJECTED: rechazar
    ASSIGNED --> ASSIGNED: reasignar a otro departamento
    ASSIGNED --> IN_PROGRESS: el técnico empieza
    IN_PROGRESS --> RESOLVED: el técnico resuelve
    RESOLVED --> CLOSED: cerrar, o pasa el plazo
    RESOLVED --> REOPENED: reabrir
    REOPENED --> ASSIGNED: reasignar
    REJECTED --> [*]
    CLOSED --> [*]
```

- Qué transición es válida lo decide `incidents` (`IncidentStatus.canTransitionTo`); `lifecycle` no repite la tabla. Una transición no permitida responde 409 `INVALID_STATUS_TRANSITION`.
- "Pedir información" no es un estado: es un `StatusChange` `REPORTED → REPORTED` con su motivo, y la incidencia sigue en `REPORTED`.
- Reasignar no cambia el estado: deja un `StatusChange` `ASSIGNED → ASSIGNED` con su motivo, y la incidencia sigue en `ASSIGNED`.
- Una incidencia en `IN_PROGRESS` no se puede reasignar (deuda D-L7).

## Acciones y rutas

Las acciones son `POST /api/v1/incidents/{id}:<acción>` y responden 200 con la incidencia. El motivo (`reason`) es obligatorio salvo en `:start` y `:close`, y admite hasta 2000 caracteres. `ADMIN` no hace ninguna transición. Cada acción exige su rol en el servicio con `CurrentUserService.requireAnyRole`: 401 sin sesión y 403 `FORBIDDEN` sin el rol.

| Método | Ruta | Quién | Cuerpo | Efecto | Spec |
|---|---|---|---|---|---|
| POST | `:validate` | `OPERATOR` | `reason` | `REPORTED → VALIDATED` | 001 |
| POST | `:reject` | `OPERATOR` | `reason` | `REPORTED` o `VALIDATED` → `REJECTED` | 001 |
| POST | `:request-info` | `OPERATOR` | `reason` | `REPORTED → REPORTED`, sin cambiar el estado | 001 |
| POST | `:assign` | `OPERATOR` | `departmentId` y `reason` | `VALIDATED` o `REOPENED` → `ASSIGNED`; en `ASSIGNED`, reasigna | 002 |
| POST | `:set-priority` | `OPERATOR` | `priority` y `reason` | Fija la prioridad en cualquier estado salvo `REJECTED` y `CLOSED` | 004 |
| POST | `:start` | `TECHNICIAN` | — | `ASSIGNED → IN_PROGRESS`; queda como técnico de la asignación activa | 001, 002 |
| POST | `:resolve` | `TECHNICIAN` que la empezó | `reason` (nota de resolución) | `IN_PROGRESS → RESOLVED` | 001, 002 |
| POST | `:close` | `OPERATOR` | — | `RESOLVED → CLOSED` | 001 |
| POST | `:reopen` | `CITIZEN` (solo las suyas) u `OPERATOR` | `reason` | `RESOLVED → REOPENED` | 001 |
| GET | `/api/v1/incidents/{id}/status-changes` | `CITIZEN` (solo las suyas), `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Historial de estados | 001 |
| GET | `/api/v1/incidents/{id}/assignments` | `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Historial de asignaciones | 002 |
| GET | `/api/v1/incidents/{id}/priority-changes` | `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Historial de prioridad | 004 |
| GET | `/api/v1/notifications` | Cualquier usuario con sesión (solo los suyos) | — | Mis avisos | 003 |
| POST | `/api/v1/notifications/{id}:read` | Cualquier usuario con sesión (solo los suyos) | — | Marca un aviso como leído (idempotente) | 003 |
| GET, PUT | `/api/v1/notification-preferences` | Cualquier usuario con sesión (solo la suya) | `emailEnabled` (en `PUT`) | Recibir también por correo, desactivado por defecto | 005 |

Los historiales y los avisos van del más reciente al más antiguo, paginados por cursor (`pageSize` de 1 a 100, 20 por defecto; `pageToken`). Si la petición de `:resolve` llega de otro técnico, responde 403 `FORBIDDEN`.

### Orden de las comprobaciones de `:assign`

1. El cuerpo (`@Valid`): 422 `VALIDATION_ERROR`.
2. El rol `OPERATOR`: 401 o 403 `FORBIDDEN`.
3. El departamento existe y está activo: 422 `INVALID_DEPARTMENT`.
4. La incidencia, leída con bloqueo de fila (`findByIdForUpdate`): 404 `INCIDENT_NOT_FOUND`, o 409 `INCIDENT_LOCKED` si otra operación la tiene bloqueada demasiado tiempo.
5. El estado: 409 `INVALID_STATUS_TRANSITION`. En `ASSIGNED` es una reasignación y no pasa por `changeStatus`.
6. Una sola asignación activa por incidencia: si otra petición se adelanta, 409 `ASSIGNMENT_CONFLICT`.

## Una acción por dentro: `:validate`

Todas las acciones siguen el mismo camino. El cambio de estado, el historial, el evento y la auditoría van en una sola transacción: si falla una parte, no queda ninguna. Los avisos y la auditoría se guardan después del commit, en otro hilo, así que la petición no los espera y un fallo suyo no deshace la acción.

```mermaid
sequenceDiagram
    actor O as Operador
    participant C as IncidentLifecycleController
    participant S as StatusChangeService
    participant I as IncidentService (incidents)
    participant R as StatusChangeRepository
    participant N as NotificationListener
    participant E as EmailNotificationListener
    O->>C: POST /api/v1/incidents/{id}:validate con reason
    C->>C: @Valid (422 VALIDATION_ERROR)
    C->>S: validate(id, reason)
    rect rgba(127, 127, 127, 0.12)
        Note over S,R: Una sola transacción
        S->>S: requireAnyRole(OPERATOR) (401 o 403)
        S->>I: changeStatus(id, VALIDATED), con bloqueo de fila (404 o 409)
        S->>R: save(StatusChange REPORTED → VALIDATED, con el motivo)
        S->>S: publica IncidentStatusChanged y AuditableAction
    end
    S-->>C: IncidentResponse
    C-->>O: 200
    Note over N,E: Después del commit, en otro hilo
    N->>N: crea el aviso del ciudadano, salvo si lo validó él
    N-->>E: NotificationCreated, si el ciudadano quiere correo
    E->>E: envía el correo (SENT o FAILED)
```

El registro de auditoría lo guarda `identity`, también después del commit.

## Relación con otros módulos

- **Usa `incidents` (P2):** `IncidentService.changeStatus`, `findById`, `findByIdForUpdate`, `findForCurrentUser` y `changePriority`, y escucha su evento `CommentAdded`.
- **Usa `identity` (P1):** `CurrentUserService` (usuario actual y roles), `CatalogService.departmentExists` y `UserDirectory.emailOf`.
- **Lo usa `search` (P4):** solo `AssignmentService.incidentIdsAssignedTo(Long departmentId)`, para filtrar por departamento (RF07, ADR-0014). Devuelve los ids, en orden ascendente, de las incidencias cuya asignación activa es de ese departamento, incluidas las cerradas o rechazadas. No pagina (deuda D-L8), no tiene endpoint ni exige rol, y con `null` devuelve una lista vacía.

### Eventos (ADR-0004)

| Evento | Lo publica | Lo consume |
|---|---|---|
| `IncidentStatusChanged` | Cada cambio real de estado (no "pedir información" ni la reasignación). Con `actorId` nulo en el cierre automático | `NotificationListener` |
| `InformationRequested` | "Pedir información" | `NotificationListener` |
| `incidents.CommentAdded` | `incidents`, al comentar | `NotificationListener` |
| `NotificationCreated` (interno) | `NotificationListener`, si el destinatario quiere correo | `EmailNotificationListener` |
| `shared.AuditableAction` | Cada acción que cambia algo: `INCIDENT_VALIDATED`, `INCIDENT_REJECTED`, `INCIDENT_INFO_REQUESTED`, `INCIDENT_ASSIGNED`, `INCIDENT_STARTED`, `INCIDENT_RESOLVED`, `INCIDENT_CLOSED`, `INCIDENT_REOPENED` e `INCIDENT_PRIORITY_CHANGED` | `identity` (registro de auditoría) |

Los listeners son asíncronos, corren después del commit y son idempotentes: un evento repetido no duplica el aviso.

## Avisos y correo

| Cuando | A quién avisa |
|---|---|
| Cambia el estado de una incidencia | Al ciudadano que la reportó, salvo si el cambio lo hizo él |
| Un operador pide información | Al ciudadano que la reportó |
| El ciudadano comenta y el último cambio anterior es una petición de información | Al operador que la pidió, una vez por comentario |

Si el destinatario tiene activado el correo, el aviso nace en `PENDING` y se envía después del commit, con un solo intento: queda en `SENT` o en `FAILED` (deuda D-L12).

## Cierre automático

`AutoCloseTask` cierra cada día las incidencias cuyo último cambio es `RESOLVED` de hace más de N días. Cada incidencia se cierra en su propia transacción, con el actor nulo ("Sistema"): un 409 se ignora y cualquier otro fallo queda en el log sin detener las demás.

Un actor nulo es el sistema: queda con `actorId` nulo en el historial de estados, en `IncidentStatusChanged` y en la auditoría, y el cliente web lo muestra como "Sistema" (`actorLabel`, `frontend/src/lib/actor.ts`).

| Propiedad | Variable de entorno | Por defecto |
|---|---|---|
| `urbanpulse.lifecycle.auto-close-days` | `URBANPULSE_AUTO_CLOSE_DAYS` | `7` |
| `urbanpulse.lifecycle.auto-close-cron` | `URBANPULSE_AUTO_CLOSE_CRON` | `0 0 3 * * *` (`-` la desactiva) |
| `urbanpulse.mail.from` | `URBANPULSE_MAIL_FROM` | `no-reply@urbanpulse.dev` |

El servidor de correo se configura con `SPRING_MAIL_*` (ver [`docs/deployment.md`](../../deployment.md)).

## Datos (ADR-0005)

| Tabla | Migraciones |
|---|---|
| `status_changes` | `V202610281700__lifecycle_create_status_changes.sql`; `V202610301600__lifecycle_allow_system_actor.sql` (`actor_id` admite nulo) |
| `notifications` | `V202610291000__lifecycle_create_notifications.sql`; `V202610301710__lifecycle_add_notification_email_status.sql` |
| `assignments` | `V202610301000__lifecycle_create_assignments.sql` |
| `priority_changes` | `V202610301510__lifecycle_create_priority_changes.sql` |
| `notification_preferences` | `V202610301700__lifecycle_create_notification_preferences.sql` |

Sin claves ajenas a otros módulos: se referencian por id (ADR-0003). Los historiales solo añaden filas.

## Deuda técnica

Ver [`deuda-tecnica.md`](deuda-tecnica.md). Abiertas: D-L4, D-L5, D-L6, D-L7, D-L8, D-L11, D-L12, D-L13, D-L15, D-L16, D-L17 y D-L18.
