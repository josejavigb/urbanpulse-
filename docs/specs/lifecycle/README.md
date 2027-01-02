# Módulo `lifecycle` (P3)

Ciclo de vida de una incidencia después de crearla: validarla o rechazarla, asignarla a un departamento, fijar su prioridad, que un técnico la resuelva, cerrarla (a mano o por plazo) y avisar a las personas afectadas, en la app y por correo. Cubre RF09, RF10, RF11, RF12 y RF14.

- Código: `src/main/java/com/urbanpulse/backend/lifecycle/`. La API pública es el paquete raíz; `domain`, `metrics`, `notification`, `web` y `config` son internos (ADR-0003).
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
| [007 · Errores en el contrato](007-errores-en-el-contrato/spec.md) | Respuestas de error de `lifecycle` en el contrato OpenAPI (ADR-0008) | RF09–RF12, RF14 | #150 |
| [008 · Deuda D-L11, D-L12 y D-L15](008-deuda-d-l11-d-l12-d-l15/spec.md) | Lectura con bloqueo al avisar de una respuesta, reintentos del correo con reserva `SENDING` y planificador de 2 hilos | RF12, RF14 | #153 |
| [014 · Métrica de cambios de estado](014-metrica-cambios-de-estado/spec.md) | Contador `incident_status_changes_total` por estado de destino, contado después del commit, y su panel de Grafana (DD-007) | — | #311 |
| [015 · Asignar a un técnico o a un equipo](015-asignar-a-tecnico-o-equipo/spec.md) | Al asignar, un técnico o un equipo del departamento: solo él o sus miembros reciben el aviso y pueden empezarla | RF11, RF14 | #301 |
| [017 · Plazo de cierre por categoría](017-plazo-de-cierre-por-categoria/spec.md) | Plazo de cierre automático por categoría (`/api/v1/auto-close-deadlines`, solo `ADMIN`, y la pantalla `/admin/auto-close-deadlines`) y aviso al ciudadano antes del cierre | RF12, RF14, RF18 | #227 |
| [018 · Reasignar en curso](018-reasignar-en-curso/spec.md) | Reasignar una incidencia en `IN_PROGRESS`: vuelve a `ASSIGNED` y se avisa al técnico que la había empezado | RF11, RF14 | #226 |
| [021 · Máximo de cierres por ejecución](021-maximo-de-cierres-por-ejecucion/spec.md) | El cierre automático cierra como mucho 10.000 incidencias por ejecución y deja el resto para las siguientes | RF12 | #384 |
| [023 · Qué ve y qué puede hacer cada rol](023-que-ve-y-que-puede-hacer-cada-rol/spec.md) | Los historiales según el rol y sin ids de personas, `available-actions` y los historiales que solo se añaden | RF02, RF09–RF12 | #394 |
| [024 · Consultas de auditoría](024-consultas-de-auditoria/spec.md) | En el servicio de auditoría: la historia de cada incidencia, cuatro indicadores con sus tablas resumen, y sus métricas. Solo leen el auditor y el administrador | RF02, RF12, RF18 | #244 |
| [025 · Caché de indicadores](025-cache-de-indicadores/spec.md) | En el servicio de auditoría: el tiempo en cada estado se guarda 60 s en memoria, con sus métricas (ADR-0032) | RF02, RF12, RF18 | #388 |
| [027 · Rechazar una asignada, devolver y cerrar con motivo](027-rechazar-devolver-y-cerrar/spec.md) | Rechazar una asignada, `:return` del técnico, cerrar con motivo y los estados de la auditoría en sus campos | RF09, RF11, RF12, RF14, RF18 | #400 |
| [029 · Avisar a todos los reportantes](029-avisar-a-todos-los-reportantes/spec.md) | Con varios reportes en una incidencia, cada ciudadano recibe sus avisos, la confirma o la reabre y ve su historial desde su propio reporte | RF02, RF06, RF12, RF14 | #385 |
| [frontend/002 · Acciones del personal](../frontend/002-acciones-del-personal/spec.md) | Panel de acciones del personal y "Reabrir" del ciudadano | RF09–RF12 | #129 |
| [frontend/003 · Pantalla de avisos](../frontend/003-pantalla-de-avisos/spec.md) | Pantalla de avisos y conmutador del correo | RF14 | #130 |

Todas están en `estado: implementada`.

## Trazabilidad

Cada spec tiene su `plan.md` en la misma carpeta; su «Verificación final» enlaza cada criterio con el test que lo cubre. Los issues están en la tabla de specs.

| RF | Qué cubre | Specs | PR de código | Clases principales |
|---|---|---|---|---|
| RF09 | Validar, rechazar y pedir información, siempre con motivo | [001](001-cambios-de-estado/spec.md), [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #97, #98, #106; contrato de errores (spec 007) #156; cliente #131 | `StatusChangeService`, `LifecycleAction`, `IncidentLifecycleController`; `StaffActionPanel` |
| RF10 | Prioridad manual con su motivo | [004](004-prioridad/spec.md), [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #120; contrato de errores (spec 007) #156; cliente #131 | `PriorityService`, `PriorityController`, `PriorityChange`; `PriorityForm` |
| RF11 | Asignar y reasignar a un departamento, a un técnico o a un equipo | [002](002-asignacion/spec.md), [015](015-asignar-a-tecnico-o-equipo/spec.md), [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #119; contrato de errores (spec 007) #156; cliente #131; técnico o equipo #317 | `AssignmentService`, `AssignmentController`, `Assignment`; `AssignForm`, `StaffActionPanel` |
| RF12 | Empezar, resolver, cerrar (a mano o por plazo) y reabrir, con historial | [001](001-cambios-de-estado/spec.md), [006](006-cierre-por-plazo/spec.md), [frontend/002](../frontend/002-acciones-del-personal/spec.md) | #97, #98, #106, #124; contrato de errores (spec 007) #156; cliente #131 | `StatusChangeService`, `AutoCloseTask`; `StaffActionPanel`, `ReopenAction` |
| RF14 | Avisos en la app y, si el usuario lo activa, por correo | [003](003-notificaciones/spec.md), [005](005-correo/spec.md), [frontend/003](../frontend/003-pantalla-de-avisos/spec.md) | #107, #127, #154 (spec 008); contrato de errores (spec 007) #156; cliente #133 | `NotificationListener`, `NotificationService`, `NotificationPreferenceService`, `EmailNotificationListener`; `NotificationsPage` |

## Ciclo de vida

```mermaid
stateDiagram-v2
    [*] --> REPORTED: el ciudadano la crea
    REPORTED --> VALIDATED: validar
    REPORTED --> REJECTED: rechazar
    REPORTED --> REPORTED: pedir información
    VALIDATED --> ASSIGNED: asignar a un departamento
    VALIDATED --> REJECTED: rechazar
    ASSIGNED --> REJECTED: rechazar, si nunca se resolvió
    ASSIGNED --> ASSIGNED: reasignar a otro departamento
    ASSIGNED --> IN_PROGRESS: el técnico empieza
    IN_PROGRESS --> RESOLVED: el técnico resuelve
    IN_PROGRESS --> ASSIGNED: reasignar en curso, o el técnico la devuelve
    RESOLVED --> CLOSED: cerrar, o pasa el plazo
    RESOLVED --> REOPENED: reabrir
    REOPENED --> ASSIGNED: reasignar
    REJECTED --> [*]
    CLOSED --> [*]
```

Transiciones:

1. Creación → `REPORTED`: un usuario con sesión, normalmente el ciudadano, crea la incidencia.
2. `REPORTED` → `VALIDATED`: el operador la valida (`:validate`).
3. `REPORTED` → `REJECTED`: el operador la rechaza (`:reject`).
4. `REPORTED` → `REPORTED`: el operador pide información al ciudadano (`:request-info`); no cambia el estado.
5. `VALIDATED` → `ASSIGNED`: el operador la asigna a un departamento (`:assign`).
6. `VALIDATED` → `REJECTED`: el operador la rechaza.
7. `ASSIGNED` → `ASSIGNED`: el operador la reasigna a otro departamento (`:assign`); no cambia el estado.
8. `ASSIGNED` → `IN_PROGRESS`: el técnico empieza (`:start`).
9. `IN_PROGRESS` → `RESOLVED`: el técnico resuelve (`:resolve`).
10. `RESOLVED` → `CLOSED`: el operador la cierra (`:close`) o la cierra el sistema pasado el plazo.
11. `RESOLVED` → `REOPENED`: el ciudadano (o un operador) la reabre (`:reopen`).
12. `REOPENED` → `ASSIGNED`: el operador la asigna de nuevo (`:assign`).
13. `IN_PROGRESS` → `ASSIGNED`: el operador la reasigna en curso (`:assign`); quien la había empezado deja de poder resolverla y el técnico nuevo tiene que empezarla (spec 018).
14. `IN_PROGRESS` → `ASSIGNED`: el técnico que la empezó la devuelve a su departamento (`:return`), y cualquiera de él puede empezarla (spec 027).
15. `ASSIGNED` → `REJECTED`: el operador la rechaza, si nunca se resolvió (`:reject`, spec 027).

`REJECTED` y `CLOSED` son estados finales.

- Qué transición es válida lo decide `incidents` (`IncidentStatus.canTransitionTo`); `lifecycle` no repite la tabla. Una transición no permitida responde 409 `INVALID_STATUS_TRANSITION`.
- "Pedir información" no es un estado: es un `StatusChange` `REPORTED → REPORTED` con su motivo, y la incidencia sigue en `REPORTED`.
- Reasignar no cambia el estado: deja un `StatusChange` `ASSIGNED → ASSIGNED` con su motivo, y la incidencia sigue en `ASSIGNED`.
- Reasignar una incidencia en `IN_PROGRESS` la devuelve a `ASSIGNED` (spec 018): se cierra la asignación del técnico que la empezó, se le avisa de la retirada y el técnico nuevo la empieza con `:start`.
- Devolver también crea otra asignación: del mismo departamento, sin técnico ni equipo, y conserva quién la asignó.

## Acciones y rutas

Las acciones son `POST /api/v1/incidents/{id}:<acción>` y responden 200 con la incidencia. El motivo (`reason`) es obligatorio salvo en `:start` y `:confirm`, y admite hasta 2000 caracteres. `ADMIN` no hace ninguna transición. Cada acción exige su rol en el servicio con `CurrentUserService.requireAnyRole`: 401 sin sesión y 403 `FORBIDDEN` sin el rol. Quien no puede ver la incidencia recibe 404, también el técnico que empieza, resuelve o devuelve fuera de sus departamentos (spec 023).

| Método | Ruta | Quién | Cuerpo | Efecto | Spec |
|---|---|---|---|---|---|
| POST | `:validate` | `OPERATOR` | `reason` | `REPORTED → VALIDATED` | 001 |
| POST | `:reject` | `OPERATOR` | `reason` | `REPORTED`, `VALIDATED` o `ASSIGNED` (si nunca se resolvió) → `REJECTED` | 001, 027 |
| POST | `:request-info` | `OPERATOR` | `reason` | `REPORTED → REPORTED`, sin cambiar el estado | 001 |
| POST | `:assign` | `OPERATOR` | `departmentId`, `reason` y, opcional, `technicianId` o `teamId` del departamento (nunca los dos) | `VALIDATED`, `REOPENED` o `IN_PROGRESS` → `ASSIGNED`; en `ASSIGNED`, reasigna | 002, 015, 018 |
| POST | `:set-priority` | `OPERATOR` | `priority` y `reason` | Fija la prioridad en cualquier estado salvo `REJECTED` y `CLOSED` | 004 |
| POST | `:start` | `TECHNICIAN` del departamento y, si lo hay, el técnico designado o un miembro actual del equipo designado | — | `ASSIGNED → IN_PROGRESS`; queda como técnico de la asignación activa | 001, 002, 010, 015 |
| POST | `:resolve` | `TECHNICIAN` que la empezó | `reason` (nota de resolución) | `IN_PROGRESS → RESOLVED` | 001, 002 |
| POST | `:return` | `TECHNICIAN` que la empezó | `reason` | `IN_PROGRESS → ASSIGNED`, en el mismo departamento y sin técnico | 027 |
| POST | `:close` | `OPERATOR` | `reason` (qué ha comprobado) | `RESOLVED → CLOSED` | 001, 027 |
| POST | `:reopen` | `CITIZEN` (desde su reporte) u `OPERATOR` | `reason` | `RESOLVED → REOPENED` | 001, 029 |
| POST | `:confirm` | `CITIZEN` (desde su reporte) | — | `RESOLVED → CLOSED` | 016, 029 |
| GET | `/api/v1/incidents/{id}/status-changes` | `CITIZEN` (solo las suyas), `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Historial de estados, con los nombres y motivos que puede ver cada rol | 001, 023 |
| GET | `/api/v1/incidents/{id}/assignments` | `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Asignaciones, con nombres y sin ids. El técnico recibe solo la activa | 002, 023 |
| GET | `/api/v1/incidents/{id}/priority-changes` | `OPERATOR`, `TECHNICIAN` y `ADMIN` | — | Cambios de prioridad. El técnico recibe solo el último | 004, 023 |
| GET | `/api/v1/incidents/{id}/available-actions` | Quien puede ver la incidencia | — | Qué acciones puede hacer y si puede comentar y adjuntar | 023 |
| GET | `/api/v1/notifications` | Cualquier usuario con sesión (solo los suyos) | — | Mis avisos | 003 |
| POST | `/api/v1/notifications/{id}:read` | Cualquier usuario con sesión (solo los suyos) | — | Marca un aviso como leído (idempotente) | 003 |
| GET, PUT | `/api/v1/notification-preferences` | Cualquier usuario con sesión (solo la suya) | `emailEnabled` (en `PUT`) | Recibir también por correo, desactivado por defecto | 005 |

Los historiales y los avisos van del más reciente al más antiguo, paginados por cursor (`pageSize` de 1 a 100, 20 por defecto; `pageToken`).

### Qué ve y qué puede hacer cada rol (specs 023 y 027)

| | Ciudadano (la suya) | Técnico (sus departamentos) | Operador | Administrador |
|---|---|---|---|---|
| Quién hizo cada cambio de estado | "Tú", "El personal" o "El sistema" | El nombre, solo al asignar, empezar, resolver y devolver | Nombre y rol | Nombre y rol |
| Asignaciones | No | La activa | Todas | Todas |
| Cambios de prioridad | No | El último, sin el nombre | Todos | Todos |
| Acciones | Reabrir y confirmar, si está resuelta | Empezar, si le toca, y resolver o devolver, si la empezó | Validar, rechazar, pedir información, asignar, cerrar, reabrir y cambiar la prioridad, según el estado | Ninguna |

- La decisión está en un solo sitio, `ActionRules`. La usan `available-actions`, para pintar los botones, y las acciones de estado, para comprobar el permiso con la fila bloqueada.
- La web pinta lo que responde `available-actions` y no repite ninguna regla.
- El detalle, cambio a cambio y estado a estado, está en la [spec 023](023-que-ve-y-que-puede-hacer-cada-rol/spec.md), con las acciones de la [spec 027](027-rechazar-devolver-y-cerrar/spec.md).

En qué orden comprueba `:assign` la petición, y qué error da cada paso, está en la [spec 002](002-asignacion/spec.md) (decisión 8 y contrato).

## Una acción por dentro: `:validate`

Cómo leerlo: cada columna es una pieza (una persona o una clase); las flechas van de arriba abajo en el orden en que ocurren; el recuadro gris es una sola transacción (se guarda todo o nada); lo de debajo ocurre después, fuera de la petición.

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

1. El operador envía `POST :validate` con el motivo.
2. El controlador valida el cuerpo (sin motivo, 422) y llama al servicio.
3. El servicio comprueba que es `OPERATOR` (401 o 403).
4. Pide a `incidents` cambiar el estado a `VALIDATED`, con la fila bloqueada (404 si no existe, 409 si la transición no es válida).
5. Guarda el `StatusChange` `REPORTED → VALIDATED` con el motivo.
6. Publica `IncidentStatusChanged` y `AuditableAction`. Hasta aquí es una sola transacción: si algo falla, no queda nada.
7. Responde 200 con la incidencia y la petición termina.
8. Después del commit, en otro hilo: `NotificationListener` crea el aviso de cada ciudadano que la reportó; si quiere correo, `EmailNotificationListener` lo reserva y lo envía (`SENT` o `FAILED`, con reintentos solo si no puede conectar); `identity` guarda la auditoría y, en modo `remote`, la envía al servicio de auditoría ([spec 022](022-envio-a-auditoria/spec.md)).

Los avisos van después del commit para que un fallo al avisar o al enviar el correo no deshaga la acción, y para que no exista un aviso de algo que no llegó a ocurrir.

## Relación con otros módulos

- **Usa `incidents` (P2):** `IncidentService.changeStatus`, `findById`, `findByIdForUpdate`, `findForCurrentUser` y `changePriority`, y escucha su evento `CommentAdded`.
- **Usa `identity` (P1):** `CurrentUserService` (usuario actual y roles), `CatalogService.departmentExists` y `UserDirectory` (correo, nombre, rol y nombre del equipo).
- **Lo usa `search` (P4)**, solo con estos métodos y los eventos de estado, prioridad y asignación (ADR-0019 y ADR-0035):
  - `AssignmentService.assignedAmong(incidentIds, departmentIds)` y `hasAssigned(departmentIds)`, para filtrar la bandeja por departamento (RF07, spec `search/019`). El primero devuelve, de un lote de 100 ids como mucho, los que tienen la asignación activa en esos departamentos; el segundo, si tienen algo asignado. Sin endpoint ni rol.
  - `AssignmentService.incidentIdsAssignedTo(Long departmentId)`, para el límite por departamento del panel. Devuelve los ids, en orden ascendente, de las incidencias cuya asignación activa es de ese departamento, incluidas las cerradas o rechazadas. No pagina (deuda D-L8), no tiene endpoint ni exige rol, y con `null` devuelve una lista vacía.
  - `StatusChangeService.resolutionDates(int pageSize, String pageToken)`, solo para el relleno del panel (DD-006 7.3, spec `013`). Por incidencia con algún cambio de estado, en orden de `incidentId`: la fecha del primer `RESOLVED`, la del `CLOSED` y el departamento de la asignación activa. Paginado por `incidentId` (de 1 a 1.000 por página), sin endpoint ni rol; medido con 100.000 y 1.000.000 de incidencias (`013-fechas-para-el-relleno-del-panel/medicion.md`).

### Eventos (ADR-0004)

Los módulos se comunican con eventos en proceso (ADR-0004): así los avisos no bloquean la petición y `lifecycle` no depende de quien los consume.

| Evento | Lo publica | Lo consume |
|---|---|---|
| `IncidentStatusChanged` | Cada cambio real de estado (no "pedir información" ni la reasignación). Con `actorId` nulo en el cierre automático | `NotificationListener` |
| `InformationRequested` | "Pedir información" | `NotificationListener` |
| `IncidentAssigned` | Cada asignación y reasignación, con el departamento y el técnico o el equipo designado, si los hay (specs 010 y 015) | `NotificationListener` |
| `IncidentPriorityChanged` | Cada cambio real de prioridad (`PriorityService.setPriority`), con los datos e instante del `PriorityChange` guardado (spec 011) | Ninguno todavía: lo consumirá `search` en la tabla de resumen del panel (DD-006, ADR-0019) |
| `AssignedIncidentRejected` (interno) | Rechazar una asignada | `NotificationListener` |
| `IncidentReturned` (interno) | `:return`, con quién la había asignado | `NotificationListener` |
| `incidents.CommentAdded` | `incidents`, al comentar | `NotificationListener` |
| `NotificationCreated` (interno) | `NotificationListener`, si el destinatario quiere correo | `EmailNotificationListener` |
| `shared.AuditableAction` | Cada acción que cambia algo: `INCIDENT_VALIDATED`, `INCIDENT_REJECTED`, `INCIDENT_INFO_REQUESTED`, `INCIDENT_ASSIGNED`, `INCIDENT_STARTED`, `INCIDENT_RESOLVED`, `INCIDENT_RETURNED`, `INCIDENT_CLOSED`, `INCIDENT_REOPENED` e `INCIDENT_PRIORITY_CHANGED` | `identity` (registro de auditoría y envío al servicio, [spec 022](022-envio-a-auditoria/spec.md)) |

Los listeners son asíncronos, corren después del commit y son idempotentes: un evento repetido no duplica el aviso.

## Procesos automáticos

Hasta aquí cada acción empieza con una petición. Estas cosas ocurren por su cuenta, después de una acción o por horario, y no tienen endpoint: los avisos, el correo y el cierre por plazo.

### Avisos y correo

| Cuando | A quién avisa |
|---|---|
| Cambia el estado de una incidencia | A cada ciudadano que la reportó, salvo a quien hizo el cambio (spec 029) |
| Un operador pide información | A cada ciudadano que la reportó (spec 029) |
| Un ciudadano que la reportó comenta y el último cambio anterior es una petición de información | Al operador que la pidió, una vez por comentario |
| Faltan pocos días para el cierre automático | A cada ciudadano que la reportó, una vez por resolución (specs 017 y 029) |
| Un reporte se separa de su incidencia | Solo a quien lo presentó (spec 029) |
| Se asigna o reasigna una incidencia | Al técnico designado; si no hay, a cada miembro actual del equipo designado; si no hay ninguno de los dos, a cada técnico del departamento (specs 010 y 015) |
| Se rechaza una incidencia asignada | A quien le tocaba la asignación, con la misma regla (spec 027) |
| El técnico devuelve una incidencia | Al operador que la asignó (spec 027) |

El aviso a un ciudadano lleva el id y el título de su propio reporte. Quien tiene varios en la misma incidencia recibe uno solo, con el de menor id.

Si el destinatario tiene activado el correo, el aviso nace en `PENDING` y se envía después del commit. Se reserva antes (`SENDING`), para que un reenvío del evento no lo duplique, y se reintenta hasta 3 veces solo si el servidor rechaza la conexión. Queda en `SENT` o en `FAILED` (spec 008). Si la aplicación cae durante el envío, una tarea periódica lo pasa a `FAILED` cuando lleva en `SENDING` más de `urbanpulse.mail.sending-timeout` (10 min), sin reenviarlo (#260).

### Cierre automático

`AutoCloseTask` cierra cada día las incidencias cuyo último cambio es `RESOLVED` de hace más de N días. Cada incidencia se cierra en su propia transacción: un 409 se ignora y cualquier otro fallo queda en el log sin detener las demás. Cada ejecución cierra como mucho 10.000 (`urbanpulse.lifecycle.auto-close-max-per-run`), de la resuelta hace más tiempo a la más reciente, y el resto queda para las siguientes (spec 021). El cierre lo hace el sistema: queda con `actorId` nulo en el historial de estados, en `IncidentStatusChanged` y en la auditoría, y el cliente web lo muestra como "El sistema".

El plazo, el horario de la tarea y el correo se configuran con variables de entorno: ver la tabla de configuración de [`docs/deployment.md`](../../deployment.md).

### Métrica de cambios de estado

`metrics.StatusChangeMetrics` cuenta en `incident_status_changes_total` (etiqueta `to_status`) cada `StatusChange` guardado, en el `afterCommit` de su transacción: un *rollback* no cuenta (spec 014). Todos se guardan en un único sitio, `StatusChangeRecorder`, que guarda el cambio, lo cuenta y publica `IncidentStatusChanged` si el estado cambia. **Un guardado nuevo de `StatusChange` tiene que pasar por él**, o no se contará. Se ve en el panel "Cambios de estado por minuto" de Grafana.

## Datos (ADR-0005)

Cinco tablas: `status_changes`, `notifications`, `assignments`, `priority_changes` y `notification_preferences`, con sus migraciones en [`src/main/resources/db/migration/`](../../../src/main/resources/db/migration/) (las de nombre `*__lifecycle_*`). El esquema lo crean migraciones de Flyway, no Hibernate (ADR-0005); una migración integrada no se edita nunca.

Sin claves ajenas a otros módulos: se referencian por id (ADR-0003). Los historiales solo añaden filas: en `status_changes` y `priority_changes`, la base de datos rechaza `UPDATE`, `DELETE` y `TRUNCATE` (spec 023).

## Deuda técnica

Ver [`deuda-tecnica.md`](deuda-tecnica.md).
