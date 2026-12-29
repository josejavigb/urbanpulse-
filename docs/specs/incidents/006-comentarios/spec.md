---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF13]
autor: Fernan
fecha: 2026-10-25
---

# 006 · Comentarios de una incidencia

Issue: #21 · Depende del PR #53 (spec 005), que depende de #50 y #49

## Objetivo

Que en una incidencia se puedan añadir comentarios de texto y consultarlos (RF13). En concreto, que el ciudadano pueda **responder cuando un operador le solicita información**. La spec `lifecycle/001` de P3 da por hecho que esa respuesta llega "vía comentarios/adjuntos (RF13, de P2)", y hoy no existe ninguna forma de hacerlo.

## Por qué no recortar RF13 de la v1

La issue #21 proponía sacar RF13 de la v1. Al revisar lo que ya han fijado P3 y #20, recortarlo deja dos huecos:

1. **La respuesta a "solicitar información":** P3 implementa `POST /incidents/{id}:request-info` (`lifecycle/001`), pero el ciudadano no tendría por dónde contestar. Los adjuntos (#20) solo sirven si la respuesta es una foto.
2. **Los datos de resolución:** `:resolve` de P3 no tiene cuerpo (`lifecycle/001`, #29), así que tampoco hay sitio para ellos en P3.

Esta spec cubre el primer hueco con lo mínimo. El segundo se deja fuera como deuda D-19, indicada en el PR.

## Alcance

- Incluye:
  - Entidad `Comment` y su tabla `comments` (migración Flyway nueva).
  - Añadir un comentario a una incidencia y listarlos paginados por cursor, reutilizando `shared.CursorPage` y `shared.PageCursor`.
  - Las mismas reglas de permisos y estados que los adjuntos (spec 005).
  - Deudas nuevas en `docs/specs/incidents/deuda-tecnica.md`.
- Fuera de alcance:
  - Editar o borrar comentarios: son inmutables, como el historial de estados (deuda D-20).
  - Que operadores y técnicos comenten: depende de los roles de P1 (#42), deuda D-18.
  - Datos de resolución estructurados: deuda D-19, indicada en el PR.
  - Avisar al operador cuando el ciudadano responde: notificaciones de P3 (#32), deuda D-21.
  - Menciones, adjuntos dentro del comentario o formato enriquecido. Los adjuntos ya van por la spec 005.
  - Código del frontend.

## Diseño

### Dónde vive cada pieza (ADR-0003)

| Pieza | Paquete | Visibilidad |
|---|---|---|
| `CommentService` (fachada), `CommentResponse`, `AddCommentCommand`, excepción | `incidents` (raíz) | Pública |
| `Comment`, `CommentRepository` | `incidents.domain` | Interna |
| `CommentController`, `CommentCreateRequest` | `incidents.web` | Interna |

`Comment` guarda `incidentId` como `Long`, con clave ajena a `incidents` porque es del mismo módulo. `authorId` es un `Long` sin clave ajena, como `reporterId` y `uploaderId` (ADR-0003).

### Permisos y estados (los mismos que en los adjuntos)

- **Comentar y listar:** solo el dueño de la incidencia. Si no existe o es de otra persona → 404 `INCIDENT_NOT_FOUND`, igual en los dos casos, con log de acceso denegado. Se reutiliza `IncidentService.findForCurrentUser`.
- **Estados:** se puede comentar en todos los estados salvo los finales (`IncidentStatus.isFinal()`: `REJECTED` y `CLOSED`) → 409 `INCIDENT_NOT_ACCEPTING_COMMENTS`. Listar se permite en cualquier estado.
- **Sin duplicar código:** si la regla "la incidencia admite aportaciones" queda igual para adjuntos y comentarios, el plan la extrae a un único sitio, sin cambiar el comportamiento ni los códigos de error de la spec 005.

### Validación

- `body` obligatorio, no vacío ni solo espacios, de 2000 caracteres como máximo → si no, 400 (422 `VALIDATION_ERROR` cuando exista el manejador de P1, D-01).
- Se guarda tal cual, sin interpretar HTML. El frontend lo muestra como texto (React escapa por defecto), nunca con `dangerouslySetInnerHTML`.

### Listado

Mismo patrón que las specs 004 y 005: `CursorPage<CommentResponse>`, ordenado por `createdAt` y luego `id`, los dos descendentes (los más recientes primero); `pageSize` por defecto 20 (1–100); `pageToken` opaco; parámetros inválidos → 400. Si el frontend lo pinta como una conversación, invierte el orden de cada página para mostrar lo más reciente abajo.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dada una incidencia del usuario actual, cuando hace `POST /api/v1/incidents/{id}/comments` con `{ "body": "La farola sigue apagada" }`, entonces responde **201** con `Location: /api/v1/incidents/{id}/comments/{commentId}` y un `CommentResponse` con `authorId` igual al usuario actual, el `body` y el `createdAt`.
2. Dado un `body` vacío, solo con espacios, ausente o de más de 2000 caracteres, entonces **400**, y no se guarda nada. Con exactamente 2000 caracteres, **201**.
3. Dada una incidencia de otro usuario o inexistente, cuando se comenta o se lista, entonces **404** `INCIDENT_NOT_FOUND`, igual en los dos casos.
4. Dada una incidencia en `REJECTED` o `CLOSED`, cuando se comenta, entonces **409** `INCIDENT_NOT_ACCEPTING_COMMENTS`, y no se guarda nada. Listar sus comentarios sigue dando 200.
5. Dada una incidencia en `REPORTED` a la que un operador ha solicitado información (estado sin cambiar), cuando el dueño comenta, entonces **201**.
6. Dada una incidencia del usuario con 3 comentarios, cuando hace `GET /api/v1/incidents/{id}/comments?pageSize=2`, entonces recibe 2, del más reciente al más antiguo, y un `nextPageToken`; con ese token, el que falta y `nextPageToken = null`.
7. Dados dos comentarios con el mismo `createdAt`, cuando se pagina con `pageSize = 1`, entonces aparecen los dos, en orden de `id` descendente.
8. Dado un `pageSize` fuera de 1–100 o un `pageToken` que no se puede decodificar, entonces **400**.
9. Los adjuntos (spec 005) siguen respondiendo igual: mismos códigos y mismos errores, también en `REJECTED` y `CLOSED`.
10. La migración crea `comments` con sus restricciones y el índice, y `DatabaseMigrationTest` lo comprueba.
11. `ModularityTests` sigue en verde.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}/comments` | Dueño de la incidencia (usuario provisional, D-06) | `CommentCreateRequest` | 201 `CommentResponse` + `Location` | 400, 404 `INCIDENT_NOT_FOUND`, 409 `INCIDENT_NOT_ACCEPTING_COMMENTS` |
| GET | `/api/v1/incidents/{id}/comments?pageSize=20&pageToken=…` | Dueño de la incidencia | — | 200 `CursorPage<CommentResponse>` | 400, 404 `INCIDENT_NOT_FOUND` |

No hay `GET /comments/{commentId}`: la cabecera `Location` identifica el comentario creado, y el listado es la forma de consultarlo. Hasta el manejador de P1 (#40, D-01), los errores llevan el código HTTP correcto, pero el cuerpo no trae `code`.

```java
// incidents.web
public record CommentCreateRequest(@NotBlank @Size(max = 2000) String body) {}

// incidents (paquete raíz)
public record AddCommentCommand(String body) {}
public record CommentResponse(Long id, Long incidentId, Long authorId, String body, Instant createdAt) {}

// CommentService
public CommentResponse add(Long incidentId, AddCommentCommand command);
public CursorPage<CommentResponse> findForIncident(Long incidentId, int pageSize, String pageToken);
```

> Desde el 2026-12-29, `CommentResponse` lleva también `fromReporter`: verdadero si lo escribió quien reportó la incidencia, y falso si es del personal. No se devuelve de qué reporte viene (issue #390, deuda D-F7 de `frontend`).

Ejemplo para el frontend:

```http
POST /api/v1/incidents/42/comments
Content-Type: application/json

{ "body": "La farola sigue apagada, adjunto foto de esta noche." }

HTTP/1.1 201 Created
Location: http://localhost:8080/api/v1/incidents/42/comments/9

{ "id": 9, "incidentId": 42, "authorId": 1,
  "body": "La farola sigue apagada, adjunto foto de esta noche.",
  "createdAt": "2026-10-25T19:05:00Z" }
```

## Eventos (ADR-0004)

- Publica: ninguno. Nadie lo consumiría todavía, y un evento sin consumidor sería código muerto. Cuando P3 implemente las notificaciones (#32) y quiera avisar al operador, se añade `CommentAdded` en esa spec (deuda D-21).
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_create_comments.sql`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `id` | `bigint generated by default as identity` | PK |
| `incident_id` | `bigint` | no nula, FK a `incidents(id)` |
| `author_id` | `bigint` | no nula (sin FK, ADR-0003) |
| `body` | `varchar(2000)` | no nula, `check (length(trim(body)) > 0)` |
| `created_at` | `timestamp(6) with time zone` | no nula |

Índice `(incident_id, created_at desc, id desc)` para el listado.

## Impacto en otros módulos

- **P3 (lifecycle):** cubre lo que `lifecycle/001` da por hecho: el ciudadano responde a "solicitar información" con un comentario (o un adjunto). P3 no tiene que cambiar nada. Revisa: el dueño de P3.
- **P1 (identity, shared):** se usa `CurrentUserService` (provisional) y se reutilizan `CursorPage` y `PageCursor`, sin cambiarlos.
- **Frontend:** contrato de arriba; mostrar el `body` como texto.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[CONFIRMADO]` RF13 entra en la v1 con este alcance mínimo (solo comentarios de texto del dueño), en lugar de recortarse.
2. `[CONFIRMADO]` Los datos de resolución quedan fuera de esta spec: se registran como deuda D-19 y se indican en el PR. Cuando lleguen los roles (#42), se decide con P3 si van en el cuerpo de `:resolve` o como comentario.
3. `[INFERIDO]` Los comentarios son inmutables (sin editar ni borrar), igual que el historial de estados: dejan constancia de lo que se dijo (deuda D-20).
4. `[INFERIDO]` Máximo de 2000 caracteres: unas 300–350 palabras, de sobra para una respuesta.
5. `[INFERIDO]` Mismas reglas de permisos y estados que los adjuntos (spec 005), para que el ciudadano no tenga reglas distintas según aporte texto o foto.

## Deuda técnica que introduce esta spec

Se registra en `docs/specs/incidents/deuda-tecnica.md`. D-01 añade la excepción nueva.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-18 | Sin roles: solo el dueño de la incidencia comenta y lista; operadores y técnicos reciben 404, así que no pueden contestar ni preguntar por esta vía | P1 implemente los roles: permitir al personal comentar y leer | #42 |
| D-19 | Datos de resolución sin cubrir: `:resolve` (P3) no tiene cuerpo y esta spec no los estructura | P1 implemente los roles: decidir con P3 si van en el cuerpo de `:resolve` o como comentario | #29 y #42 |
| D-20 | Comentarios inmutables: sin editar, borrar ni moderar | Haya usuarios reales: decidir si se permite borrar o moderar contenido inapropiado | — |
| D-21 | No se avisa al operador cuando el ciudadano responde | P3 implemente las notificaciones: publicar `CommentAdded` | #32 |

## Preguntas abiertas

Todas resueltas: RF13 entra en la v1 con alcance mínimo (supuesto 1) y los datos de resolución quedan como deuda D-19, indicada en el PR (supuesto 2). Ninguna bloquea el plan.
