---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle
rf: [RF14]
autor: Jose Javier
fecha: 2026-10-27
---

# 003 · Notificaciones en la app

> **Nota (2026-12-29):** la spec [`lifecycle/029`](../029-avisar-a-todos-los-reportantes/spec.md) cambia los criterios 1 a 4. Una incidencia puede tener varios reportantes: el aviso llega a cada uno con su reporte, salvo a quien hizo el cambio, y el operador recibe la respuesta de cualquiera.

## Objetivo

Avisar dentro de la app de los cambios relevantes de una incidencia (RF14) sin que la acción que los provoca tenga que esperar: al ciudadano cuando su incidencia cambia de estado o le piden información, y al operador cuando el ciudadano responde a lo que le pidió.

## Alcance

- Incluye:
  - La entidad `Notification` y la tabla `notifications`.
  - Avisar al ciudadano que reportó la incidencia de cada cambio real de estado (`IncidentStatusChanged`, spec 001), salvo de los que hace él mismo.
  - Un evento nuevo, `InformationRequested`, que `lifecycle` publica al solicitar información, y el aviso al ciudadano con el motivo.
  - Un evento nuevo, `CommentAdded`, que `incidents` publica al añadir un comentario, y el aviso al operador que solicitó la información. Cierra la deuda D-21 de `incidents`.
  - Listar mis notificaciones y marcar una como leída.
- Fuera de alcance:
  - Correo, push u otros canales: esta spec solo crea las notificaciones dentro de la app. El correo llegó después con la spec `lifecycle/005` (ADR-0013).
  - Avisos de cambios de prioridad (#58): son internos del personal.
  - Elegir canales por tipo de aviso: el usuario solo activa o desactiva el correo para todos sus avisos (spec `lifecycle/005`), y el aviso en la app llega siempre. La reasignación no genera aviso, porque no cambia el estado ni publica `IncidentStatusChanged` (spec `lifecycle/002`).
  - Preferencias de notificación por usuario y borrar notificaciones.
  - Avisos en tiempo real (WebSocket): tecnología nueva sin ADR. El frontend consulta el listado.

## Decisiones de diseño

1. **"Solicitar información" avisa con su propio evento.** No publica `IncidentStatusChanged` porque el estado no cambia (spec 001, criterio 5). Publicar ese evento sin cambio de estado confundiría a quien lo escucha: los listeners de esta misma spec avisarían de un cambio de estado que no ha ocurrido.
2. **No se avisa a quien hace el cambio.** Si el ciudadano reabre su propia incidencia, no recibe un aviso de lo que acaba de hacer. Quien hace el cambio es el `actorId` del evento.
3. **La respuesta del ciudadano solo avisa si había una solicitud pendiente.** Se considera pendiente cuando el último `StatusChange` de la incidencia **anterior al comentario** (`CommentAdded.createdAt`) es una solicitud de información (`REPORTED → REPORTED`). Se mira el instante del comentario y no el de cuando se ejecuta el listener, que es asíncrono: si el operador cambia el estado entre medias, el aviso no se pierde. Se avisa al operador que la hizo (su `actorId`), y **cada comentario avisa mientras la solicitud siga pendiente**. Un comentario sin solicitud pendiente no avisa a nadie. Solo avisan los comentarios del dueño de la incidencia: el listener descarta los del personal, que también puede comentar desde que se cerró la D-18 de `incidents` (spec `incidents/008`).

   > Actualizada por la spec 008 (D-L11): el último cambio es el anterior **o igual** al instante del comentario, y el listener lee antes la incidencia con bloqueo (`findByIdForUpdate`) para esperar a los cambios de estado en curso.

4. **El mensaje se guarda ya redactado**, con una plantilla fija en español. El frontend solo lo muestra.
5. **La infraestructura de eventos es la de ADR-0004**, que activa la cadena de PR de P5. `@EnableAsync` ya está activo en `develop` desde la #77 (`urbancontext.config.UrbanContextConfiguration`). El registro JDBC de publicaciones está en `develop` desde la #82.
6. **Los listeners son idempotentes: una notificación por evento y destinatario, aunque el evento llegue repetido.** Con el registro de la #82, cada `@ApplicationModuleListener` recibe el evento al menos una vez: si un listener falla, la publicación queda pendiente y se reenvía en el siguiente arranque. Se garantiza con una clave única por evento y destinatario en `notifications` (ver "Datos"): si la notificación ya existe, el listener no crea otra y termina sin error. Un evento reenviado produce siempre la misma clave, porque sale solo de campos del evento:
   - `CommentAdded`: `commentId`, que es único (`CommentAdded:<commentId>`).
   - `IncidentStatusChanged`: `IncidentStatusChanged:<incidentId>:<toStatus>:<occurredAt>`.
   - `InformationRequested`: `InformationRequested:<incidentId>:<occurredAt>`.

   Estos dos no traen identificador propio, así que la clave se deriva de sus campos. `occurredAt` es el `createdAt` del `StatusChange`, truncado a microsegundos, así que un reenvío da la misma clave. Dos cambios de la misma incidencia al mismo estado en el mismo microsegundo compartirían clave y solo se avisaría una vez; se acepta.

## Criterios de aceptación

1. Dado un cambio real de estado hecho por un operador o un técnico, cuando se publica `IncidentStatusChanged`, entonces se crea una `Notification` para el ciudadano que reportó la incidencia, con el título de la incidencia y el estado nuevo, y la petición que cambió el estado no espera a que se cree.
2. Dado que el ciudadano reabre su propia incidencia, cuando se publica `IncidentStatusChanged`, entonces no se crea ninguna notificación para él.
3. Dado que un operador solicita información sobre una incidencia, cuando se guarda la solicitud, entonces se publica `InformationRequested` y se crea una `Notification` para el ciudadano que la reportó, con el motivo.
4. Dado una incidencia cuyo último `StatusChange` anterior al comentario es una solicitud de información, cuando su dueño añade un comentario, entonces se crea una `Notification` para el operador que la solicitó, una por cada comentario mientras siga pendiente. Si ese `StatusChange` no es una solicitud de información, no se crea ninguna.
5. Dado que crear la notificación falla, cuando ocurre, entonces el cambio de estado o el comentario ya confirmados no se revierten, y el registro JDBC de publicaciones (#82) reenvía el evento en el siguiente arranque. Dado que el mismo evento llega dos veces, cuando se procesa, entonces no se duplica la notificación.
6. Dado un usuario autenticado, cuando consulta `GET /api/v1/notifications`, entonces recibe solo las suyas, de la más reciente a la más antigua, paginadas por cursor.
7. Dado una notificación suya, cuando la marca como leída, entonces queda con `read = true`. Si ya lo estaba, responde igual (es idempotente). Si no existe o es de otra persona, responde 404.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications?pageSize=&pageToken=` | Cualquier usuario autenticado (solo las suyas) | — | 200 `CursorPage<NotificationResponse>` | 401, 400 `INVALID_PAGE_TOKEN`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/notifications/{id}:read` | Cualquier usuario autenticado (solo las suyas) | — | 200 `NotificationResponse` | 401, 404 `NOTIFICATION_NOT_FOUND` |

`pageSize` de 1 a 100, 20 por defecto, como el resto de listados.

Las dos rutas responden además 400 `MALFORMED_REQUEST` (ADR-0008) si `pageSize` o el `{id}` no es un número.

```java
record NotificationResponse(Long id, Long incidentId, String message, boolean read, Instant createdAt) {}
```

## Eventos (ADR-0004)

- Publica:
  - `lifecycle.InformationRequested(Long incidentId, Long actorId, String reason, Instant occurredAt)`, desde la acción de solicitar información de la spec 001.
- Consume: con `@ApplicationModuleListener` (asíncrono y después del commit):
  - `lifecycle.IncidentStatusChanged` (spec 001).
  - `lifecycle.InformationRequested`.
  - `incidents.CommentAdded(Long incidentId, Long commentId, Long authorId, Instant createdAt)`, nuevo en `incidents`.

## Datos (ADR-0005)

Tabla nueva `notifications`, en la migración `V202610291000__lifecycle_create_notifications.sql`: `id`, `recipient_id` e `incident_id` (sin FK: entre módulos se referencia por id, ADR-0003), `message` (el texto ya redactado, hasta 2400 caracteres: el título, de hasta 200, el motivo, de hasta 2000, y el texto de la plantilla), `read` (boolean, `false` por defecto), `event_key` (hasta 120 caracteres; identifica el evento de origen, ver la decisión 6) y `created_at`. Restricción `unique (event_key, recipient_id)` para que un evento repetido no duplique la notificación (decisión 6). Índice `(recipient_id, created_at desc, id desc)` para el listado.

## Impacto en otros módulos

- **P2 (incidents):** se añade el record `CommentAdded` en el paquete raíz y su publicación en `CommentService.add`. Cierra la D-21 de `incidents`. Los listeners leen el título y el `reporterId` con `IncidentService.findById`, porque fuera de una petición no hay usuario actual.
- **P1 (identity):** `currentUserId()` para "mis notificaciones" y para marcar como leída. Los listeners no lo usan, porque lanzaría 401 fuera de una petición (spec `identity/003`): usan siempre el `actorId` del evento (spec 001, revisada en la #96).
- **P5 (urbancontext):** la infraestructura de eventos de su cadena de PR. `@EnableAsync` ya está en `develop` (#77); el registro JDBC llegó con la #82.
- **lifecycle (spec 001, #27):** la acción de solicitar información publica `InformationRequested`. Se añade en el PR de esta spec.

## Supuestos

- `[CONFIRMADO]` En la v1 solo hay notificaciones dentro de la app (`.agents/context/domain.md`).
- `[INFERIDO]` El enunciado dice que una `Notification` tiene "estado de entrega". Dentro de la app se interpreta como leída o no leída (`read`). Es una interpretación, no un requisito aparte de esta spec.
- `[CONFIRMADO]` El dueño de la incidencia y el personal pueden comentar (D-18 de `incidents`, cerrada en la spec `incidents/008`). El criterio 4 solo se aplica a los comentarios del dueño: el listener compara el autor del `CommentAdded` con el `reporterId` (decisión 3).
- `[CONFIRMADO]` `@EnableAsync` ya está en `develop` (#77).
- `[CONFIRMADO]` El registro JDBC de la #82 está en `develop`: un evento cuyo listener falla se reenvía al arrancar (D-L10 cerrada en la spec 002).

## Preguntas abiertas

Ninguna. La clave de `IncidentStatusChanged` e `InformationRequested` se decidió con la opción de derivarla de sus campos (decisión 6).
