---
estado: borrador        # borrador | aprobada | implementada
modulo: lifecycle
rf: [RF14]
autor: Jose Javier
fecha: 2026-10-27
---

# 003 · Notificaciones en la app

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
  - Correo, push u otros canales: en la v1 solo hay notificaciones dentro de la app (`.agents/context/domain.md`).
  - Avisos de cambios de prioridad (#58): son internos del personal.
  - Preferencias de notificación por usuario y borrar notificaciones.
  - Avisos en tiempo real (WebSocket): tecnología nueva sin ADR. El frontend consulta el listado.

## Decisiones de diseño

1. **"Solicitar información" avisa con su propio evento.** No publica `IncidentStatusChanged` porque el estado no cambia (spec 001, criterio 5). Publicar ese evento sin cambio de estado confundiría a quien lo escucha: los listeners de esta misma spec avisarían de un cambio de estado que no ha ocurrido.
2. **No se avisa a quien hace el cambio.** Si el ciudadano reabre su propia incidencia, no recibe un aviso de lo que acaba de hacer. Quien hace el cambio es el `actorId` del evento.
3. **La respuesta del ciudadano solo avisa si había una solicitud pendiente.** Se considera pendiente cuando el último `StatusChange` de la incidencia **anterior al comentario** (`CommentAdded.createdAt`) es una solicitud de información (`REPORTED → REPORTED`). Se mira el instante del comentario y no el de cuando se ejecuta el listener, que es asíncrono: si el operador cambia el estado entre medias, el aviso no se pierde. Se avisa al operador que la hizo (su `actorId`), y **cada comentario avisa mientras la solicitud siga pendiente**. Un comentario sin solicitud pendiente no avisa a nadie. Solo avisan los comentarios del dueño de la incidencia: hoy es el único que puede comentar (D-18 de `incidents`, abierta).
4. **El mensaje se guarda ya redactado**, con una plantilla fija en español. El frontend solo lo muestra.
5. **La infraestructura de eventos es la de ADR-0004**, que activa la cadena de PR de P5. `@EnableAsync` ya está activo en `develop` desde la #77 (`urbancontext.config.UrbanContextConfiguration`). El registro JDBC de publicaciones llega con la #82, todavía pendiente. Esta spec no la activa por su cuenta.
6. **Los listeners son idempotentes: una notificación por evento y destinatario, aunque el evento llegue repetido.** Con el registro de la #82, cada `@ApplicationModuleListener` recibe el evento al menos una vez: si un listener falla, la publicación queda pendiente y se reenvía en el siguiente arranque. Se garantiza con una clave única por evento y destinatario en `notifications` (ver "Datos"): si la notificación ya existe, el listener no crea otra y termina sin error. Un evento reenviado produce siempre la misma clave, porque sale solo de campos del evento:
   - `CommentAdded`: `commentId`, que es único (`CommentAdded:<commentId>`).
   - `IncidentStatusChanged` e `InformationRequested`: no traen identificador propio. Cómo se forma la clave es una pregunta abierta (ver "Preguntas abiertas").

## Criterios de aceptación

1. Dado un cambio real de estado hecho por un operador o un técnico, cuando se publica `IncidentStatusChanged`, entonces se crea una `Notification` para el ciudadano que reportó la incidencia, con el título de la incidencia y el estado nuevo, y la petición que cambió el estado no espera a que se cree.
2. Dado que el ciudadano reabre su propia incidencia, cuando se publica `IncidentStatusChanged`, entonces no se crea ninguna notificación para él.
3. Dado que un operador solicita información sobre una incidencia, cuando se guarda la solicitud, entonces se publica `InformationRequested` y se crea una `Notification` para el ciudadano que la reportó, con el motivo.
4. Dado una incidencia cuyo último `StatusChange` anterior al comentario es una solicitud de información, cuando su dueño añade un comentario, entonces se crea una `Notification` para el operador que la solicitó, una por cada comentario mientras siga pendiente. Si ese `StatusChange` no es una solicitud de información, no se crea ninguna.
5. Dado que crear la notificación falla, cuando ocurre, entonces el cambio de estado o el comentario ya confirmados no se revierten, y la publicación queda pendiente y se reenvía en el siguiente arranque (registro de publicaciones, ADR-0004). Al reenviarse, no se duplica la notificación.
6. Dado un usuario autenticado, cuando consulta `GET /api/v1/notifications`, entonces recibe solo las suyas, de la más reciente a la más antigua, paginadas por cursor.
7. Dado una notificación suya, cuando la marca como leída, entonces queda con `read = true`. Si ya lo estaba, responde igual (es idempotente). Si no existe o es de otra persona, responde 404.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications?pageSize=&pageToken=` | Cualquier usuario autenticado (solo las suyas) | — | 200 `CursorPage<NotificationResponse>` | 401, 400 `INVALID_PAGE_TOKEN`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/notifications/{id}:read` | Cualquier usuario autenticado (solo las suyas) | — | 200 `NotificationResponse` | 401, 404 `NOTIFICATION_NOT_FOUND` |

`pageSize` de 1 a 100, 20 por defecto, como el resto de listados.

```java
record NotificationResponse(Long id, Long incidentId, String message, boolean read, Instant createdAt) {}
```

## Eventos (ADR-0004)

- Publica:
  - `lifecycle.InformationRequested(Long incidentId, Long actorId, String reason, Instant occurredAt)`, desde la acción de solicitar información de la spec 001.
- Consume, con `@ApplicationModuleListener` (asíncrono y después del commit):
  - `lifecycle.IncidentStatusChanged` (spec 001).
  - `lifecycle.InformationRequested`.
  - `incidents.CommentAdded(Long incidentId, Long commentId, Long authorId, Instant createdAt)`, nuevo en `incidents`.

## Datos (ADR-0005)

Tabla nueva `notifications`: `id`, `recipient_id` e `incident_id` (sin FK: entre módulos se referencia por id, ADR-0003), `message` (el texto ya redactado, con espacio para el título y el motivo; la longitud exacta se fija en el plan), `read` (boolean, `false` por defecto), `event_key` (identifica el evento de origen: su tipo y los ids que lo distinguen, como la incidencia, el estado nuevo y el instante) y `created_at`. Restricción `unique (event_key, recipient_id)` para que un evento repetido no duplique la notificación (decisión 6). Índice `(recipient_id, created_at desc, id desc)` para el listado.

## Impacto en otros módulos

- **P2 (incidents):** se añade el record `CommentAdded` en el paquete raíz y su publicación en `CommentService.add`. Lo hace P3, declarado en el plan, y Fernando lo revisa y lo aprueba en el PR. Cierra la D-21 de `incidents`. Los listeners leen el título y el `reporterId` con `IncidentService.findById`, porque fuera de una petición no hay usuario actual.
- **P1 (identity):** `currentUserId()` para "mis notificaciones" y para marcar como leída. Los listeners no lo usan, porque lanzaría 401 fuera de una petición (spec `identity/003`): usan siempre el `actorId` del evento (spec 001, revisada en la #96).
- **P5 (urbancontext):** la infraestructura de eventos de su cadena de PR. `@EnableAsync` ya está en `develop` (#77); el registro JDBC llega con la #82. Si la #82 no está fusionada cuando se construya esta spec, se coordina con P5 en vez de activarlo dos veces.
- **lifecycle (spec 001, #27):** la acción de solicitar información publica `InformationRequested`. Se añade en el PR de esta spec.

## Supuestos

- `[CONFIRMADO]` En la v1 solo hay notificaciones dentro de la app (`.agents/context/domain.md`).
- `[INFERIDO]` El enunciado dice que una `Notification` tiene "estado de entrega". Dentro de la app se interpreta como leída o no leída (`read`). Es una interpretación, no un requisito aparte de esta spec.
- `[CONFIRMADO]` Solo el dueño de la incidencia puede comentar (D-18 de `incidents`, abierta), así que el autor de un `CommentAdded` es el ciudadano. Si la D-18 se cierra y comenta el personal, el criterio 4 sigue aplicándose solo a los comentarios del dueño (decisión 3).
- `[CONFIRMADO]` `@EnableAsync` ya está en `develop` (#77).
- `[INFERIDO]` El registro JDBC de la #82 estará en `develop` cuando se construya esta spec.

## Preguntas abiertas

- `[ABIERTA]` **Clave de `IncidentStatusChanged` e `InformationRequested` (decisión 6).** Ninguno de los dos trae identificador propio: `IncidentStatusChanged(incidentId, fromStatus, toStatus, actorId, occurredAt)` (ya en `develop`) e `InformationRequested(incidentId, actorId, reason, occurredAt)` (nuevo en esta spec).
  - (a) Derivarla de sus campos: `IncidentStatusChanged:<incidentId>:<toStatus>:<occurredAt>` e `InformationRequested:<incidentId>:<occurredAt>`. `occurredAt` es el `createdAt` del `StatusChange`, truncado a microsegundos, así que un reenvío da la misma clave. No cambia ningún evento, pero dos cambios de la misma incidencia al mismo estado en el mismo microsegundo compartirían clave y solo se avisaría una vez.
  - (b) Añadir `statusChangeId` a los dos eventos y usarlo como clave (`IncidentStatusChanged:<statusChangeId>`). Es única por construcción. Es un cambio de `lifecycle` (P3), sin consumidores todavía: `IncidentStatusChanged` se publica desde la #98 y nadie lo escucha.
  - Recomendación: (b), porque la clave no depende de que dos cambios no coincidan en el tiempo y el cambio queda dentro de P3. Se decide antes del plan de esta spec.