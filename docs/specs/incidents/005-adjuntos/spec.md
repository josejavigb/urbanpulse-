---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF05, RF13]
autor: Fernan
fecha: 2026-10-25
---

# 005 · Adjuntos de una incidencia: subida, listado y descarga autorizada

Issue: #20 · Depende del PR #50 (spec 004), que a su vez depende del #49 (spec 003)

## Objetivo

Que el ciudadano adjunte fotografías y vídeos a sus incidencias desde el navegador (RF05 y la parte de evidencias de RF13), guardados fuera de la base de datos (ADR-0010), y que solo pueda listarlos y descargarlos quien tiene permiso.

## Alcance

- Incluye:
  - Entidad `Attachment` y su tabla `attachments` (migración Flyway nueva).
  - Puerto `AttachmentStorage` (`store`, `load`, `delete`) e implementación en disco local `LocalFileSystemAttachmentStorage` (ADR-0010).
  - Subida de un fichero por petición, con validación de tamaño y del **tipo real** del fichero (sus primeros bytes), no solo de la cabecera `Content-Type`.
  - Listado paginado de los adjuntos de una incidencia, reutilizando `shared.CursorPage` y `shared.PageCursor` (spec 004).
  - Descarga del contenido solo a través de un endpoint que comprueba permisos.
  - Configuración `urbanpulse.storage.path` y límite de tamaño de multipart.
  - Deudas nuevas en `docs/specs/incidents/deuda-tecnica.md`.
- Fuera de alcance:
  - Borrar adjuntos por la API (el `delete` del puerto solo se usa para no dejar ficheros huérfanos si el alta falla).
  - Que operadores y técnicos suban o descarguen adjuntos de incidencias ajenas: depende de los roles de P1 (#42), deuda D-11.
  - Almacenamiento en S3 o varias instancias del backend (deuda D-12).
  - Miniaturas, recompresión, borrado de metadatos EXIF o antivirus (deuda D-17).
  - Código del frontend.
  - **Modificar ADR-0010.** Los ADR no se modifican: si una decisión cambia, se crea un ADR nuevo que lo sustituye. `uploaderId` es un dato de esta spec, no una decisión de arquitectura, y no hace falta tocar el ADR para añadirlo.

## Diseño

### Dónde vive cada pieza (ADR-0003)

| Pieza | Paquete | Visibilidad |
|---|---|---|
| `AttachmentService` (fachada), `AttachmentResponse`, excepciones | `incidents` (raíz) | Pública |
| `Attachment`, `AttachmentRepository`, `AttachmentType` | `incidents.domain` | Interna |
| `AttachmentStorage` (puerto), `LocalFileSystemAttachmentStorage` | `incidents.storage` | Interna |
| `AttachmentController` | `incidents.web` | Interna |

`Attachment` guarda `incidentId` como `Long`. Al ser del mismo módulo, la tabla puede tener clave ajena a `incidents`. `uploaderId` es un `Long` sin clave ajena, igual que `reporterId` (ADR-0003).

### Permisos (sin roles hasta #42)

Se reutiliza el criterio de la spec 004: la incidencia debe ser del usuario actual (`reporterId == currentUserId`). Si no existe o es de otra persona → 404 `INCIDENT_NOT_FOUND`, igual en los dos casos, con log de acceso denegado.

| Acción | Quién puede |
|---|---|
| Subir | El dueño de la incidencia |
| Listar | El dueño de la incidencia |
| Descargar | El dueño de la incidencia a la que pertenece el adjunto; si no, 404 `ATTACHMENT_NOT_FOUND` |

Con estas reglas, en la v1 `uploaderId` siempre coincide con el `reporterId` de la incidencia. Se guarda igualmente porque el personal también subirá adjuntos cuando lleguen los roles (#42), y así no hará falta otra migración.

### Validación del fichero

1. **Tamaño:** máximo **20 MB** (20 971 520 bytes) por fichero, con `spring.servlet.multipart.max-file-size: 20MB` y `max-request-size: 21MB` (margen para las cabeceras del multipart). Un fichero vacío (0 bytes) se rechaza.
2. **Tipo real**, según los primeros bytes del fichero (sin dependencias nuevas, un enum `AttachmentType`):

   | Tipo | `contentType` | Firma (bytes) | Extensión |
   |---|---|---|---|
   | JPEG | `image/jpeg` | `FF D8 FF` en las posiciones 0–2 | `jpg` |
   | PNG | `image/png` | `89 50 4E 47 0D 0A 1A 0A` en las posiciones 0–7 | `png` |
   | MP4 | `video/mp4` | `66 74 79 70` (`ftyp` en ASCII) en las posiciones 4–7 **y** marca principal (posiciones 8–11) en la lista cerrada `isom`, `iso2`, `mp41`, `mp42`, `avc1`, `iso4`, `iso5`, `iso6` | `mp4` |

3. **Coherencia:** el `Content-Type` que envía el cliente debe coincidir con el tipo detectado. Si no coincide, o no se detecta ninguno de los tres → 422 `ATTACHMENT_TYPE_NOT_ALLOWED`. Se guarda el tipo detectado.
4. **Nombre en disco:** siempre un UUID generado (`storageKey`). El nombre que envía el cliente no se usa ni se guarda. El almacenamiento resuelve la ruta, la normaliza y comprueba que queda dentro de `urbanpulse.storage.path`; si no, la rechaza (path traversal).
5. **Integridad:** `sha256` (64 caracteres hexadecimales) y `sizeBytes` se calculan mientras se escribe el fichero.

### Fichero y metadatos, juntos o nada

- Nunca debe quedar una fila en `attachments` sin su fichero: el fichero se escribe antes del commit.
- Si la transacción se deshace después de escribir el fichero, se borra con `AttachmentStorage.delete`.
- Solo puede quedar un fichero huérfano si el proceso cae entre la escritura y el commit, o si falla ese borrado (deuda D-14).

### Dónde se guardan los ficheros

- `urbanpulse.storage.path: ${URBANPULSE_STORAGE_PATH:./data/attachments}`. El directorio se crea al arrancar si no existe, y `data/` se añade a `.gitignore`.
- Hoy el backend no corre en `docker-compose.yml` (solo PostgreSQL), así que el volumen que menciona ADR-0010 no aplica todavía (deuda D-13).
- Los tests usan un directorio temporal.

### Listado

Mismo patrón que la spec 004: `CursorPage<AttachmentResponse>`, ordenado por `createdAt` y luego `id`, los dos descendentes; `pageSize` por defecto 20 (1–100); `pageToken` opaco; parámetros inválidos → 400.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un JPEG válido de una incidencia del usuario actual, cuando hace `POST /api/v1/incidents/{id}/attachments` (multipart, campo `file`), entonces responde **201** con `Location: /api/v1/attachments/{attachmentId}/content` y un `AttachmentResponse` con `contentType = image/jpeg`, el `sizeBytes` y el `sha256` correctos, y el fichero existe en `urbanpulse.storage.path` con el nombre `storageKey`.
2. Lo mismo con un PNG y con un MP4 válidos.
3. Dado un fichero cuyo contenido no es JPEG, PNG ni MP4 (por ejemplo, un PDF o un texto), cuando se sube, entonces **422** `ATTACHMENT_TYPE_NOT_ALLOWED`, y no se guardan ni fila ni fichero.
4. Dado un fichero de texto enviado con `Content-Type: image/jpeg` (cabecera falsa), entonces **422**, y no se guarda nada.
5. Dado un fichero mayor que el máximo, entonces **413**, y no se guarda nada. Dado un fichero vacío, entonces **422**.
6. Dado un fichero con el nombre `../../etc/passwd`, cuando se sube un contenido válido, entonces se guarda con un `storageKey` UUID dentro de `urbanpulse.storage.path`, y no se crea nada fuera. Además, el almacenamiento rechaza cargar una clave que, resuelta, quede fuera de ese directorio.
7. Dada una incidencia de otro usuario o inexistente, cuando se sube o se lista, entonces **404** `INCIDENT_NOT_FOUND`, igual en los dos casos.
8. Dada una incidencia del usuario con 3 adjuntos, cuando hace `GET /api/v1/incidents/{id}/attachments?pageSize=2`, entonces recibe 2, del más reciente al más antiguo, y un `nextPageToken`; con ese token, el que falta y `nextPageToken = null`.
9. Dado un adjunto de una incidencia del usuario, cuando hace `GET /api/v1/attachments/{attachmentId}/content`, entonces **200** con los mismos bytes que subió, `Content-Type` del tipo detectado, `Content-Length`, `Content-Disposition: inline; filename="attachment-{attachmentId}.{ext}"` y `X-Content-Type-Options: nosniff`.
10. Dado un adjunto de una incidencia de otro usuario, o un id que no existe, cuando lo descarga, entonces **404** `ATTACHMENT_NOT_FOUND`, igual en los dos casos, con log de acceso denegado.
11. Si falla el guardado de la fila después de escribir el fichero (la transacción se deshace), entonces el fichero se borra.
12. Dada una incidencia en estado `REJECTED` o `CLOSED` (estados finales, sin transiciones de salida), cuando se sube, entonces **409** `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`, y no se guarda nada.
13. La migración crea `attachments` con sus restricciones, y `DatabaseMigrationTest` lo comprueba.
14. `ModularityTests` sigue en verde: `incidents.storage`, `incidents.domain` e `incidents.web` son internos, y `shared` no depende de `incidents`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}/attachments` | Dueño de la incidencia (usuario provisional, D-06) | `multipart/form-data`, campo `file` | 201 `AttachmentResponse` + `Location` | 400 (falta `file`), 404 `INCIDENT_NOT_FOUND`, 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`, 413 (tamaño), 422 `ATTACHMENT_TYPE_NOT_ALLOWED` |
| GET | `/api/v1/incidents/{id}/attachments?pageSize=20&pageToken=…` | Dueño de la incidencia | — | 200 `CursorPage<AttachmentResponse>` | 400, 404 `INCIDENT_NOT_FOUND` |
| GET | `/api/v1/attachments/{attachmentId}/content` | Dueño de la incidencia del adjunto | — | 200, el fichero | 404 `ATTACHMENT_NOT_FOUND` |

Hasta que exista el manejador de P1 (#40, D-01), los errores llevan el código HTTP correcto mediante `@ResponseStatus` provisional, pero el cuerpo no trae `code`. Los códigos de la tabla son los que tendrá con el manejador.

```java
// incidents (paquete raíz)
public record AttachmentResponse(Long id, Long incidentId, Long uploaderId, String contentType,
                                 long sizeBytes, String sha256, Instant createdAt) {}

// AttachmentService
public AttachmentResponse upload(Long incidentId, String declaredContentType, InputStream content);
public CursorPage<AttachmentResponse> findForIncident(Long incidentId, int pageSize, String pageToken);
public AttachmentContent loadContent(Long attachmentId);   // stream + contentType + sizeBytes + filename

// incidents.storage (interno)
interface AttachmentStorage {
    void store(String storageKey, InputStream content);   // o que devuelva sizeBytes y sha256
    InputStream load(String storageKey);
    void delete(String storageKey);
}
```

Las firmas exactas (cómo se pasa el tamaño, si `store` devuelve el hash, cómo se representa `AttachmentContent`) las fija el plan, respetando esta forma.

Ejemplo para el frontend:

```http
POST /api/v1/incidents/42/attachments
Content-Type: multipart/form-data; boundary=…
(campo file: farola.jpg, image/jpeg)

HTTP/1.1 201 Created
Location: http://localhost:8080/api/v1/attachments/7/content

{ "id": 7, "incidentId": 42, "uploaderId": 1, "contentType": "image/jpeg",
  "sizeBytes": 2483112, "sha256": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
  "createdAt": "2026-10-25T13:40:00Z" }
```

En el navegador: `<input type="file" accept="image/jpeg,image/png,video/mp4">` y, para mostrarlo, `<img src="/api/v1/attachments/7/content">` o `<video src=…>`.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_create_attachments.sql`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `id` | `bigint generated by default as identity` | PK |
| `incident_id` | `bigint` | no nula, FK a `incidents(id)` |
| `uploader_id` | `bigint` | no nula (sin FK, ADR-0003) |
| `storage_key` | `varchar(36)` | no nula, única |
| `content_type` | `varchar(50)` | no nula, `check in ('image/jpeg', 'image/png', 'video/mp4')` |
| `size_bytes` | `bigint` | no nula, `check > 0` |
| `sha256` | `char(64)` | no nula |
| `created_at` | `timestamp(6) with time zone` | no nula |

Índice `(incident_id, created_at desc, id desc)` para el listado.

## Impacto en otros módulos

- **P1 (identity, shared):** se usa `CurrentUserService` (provisional, D-06) y se reutilizan `CursorPage` y `PageCursor`, sin cambiarlos.
- **P3 (lifecycle):** ninguno. Cuando `:resolve` quiera evidencias, podrá usar `AttachmentService` desde el paquete raíz.
- **Despliegue:** carpeta `data/attachments` en local; volumen cuando se dockerice el backend (D-13).
- **Frontend:** contrato de arriba.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[CONFIRMADO]` Tamaño máximo de 20 MB por fichero, igual para fotos y vídeos.
2. `[CONFIRMADO]` Se puede subir en todos los estados salvo `REJECTED` y `CLOSED`, que son finales; en esos dos, 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`. Listar y descargar se permite en cualquier estado.
3. `[CONFIRMADO]` ADR-0010 no se modifica (regla del equipo: los ADR no se modifican, se crean otros nuevos). `uploaderId` queda definido en esta spec.
4. `[INFERIDO]` Sin límite de adjuntos por incidencia en la v1 (deuda D-15). El listado va paginado, así que no hay respuestas enormes.
5. `[INFERIDO]` Al devolver un `Resource`, Spring MVC atiende peticiones con `Range`, que el navegador usa para avanzar en un vídeo. Se verifica al implementar; si no es así, se anota como deuda y no se implementa a mano.
6. `[INFERIDO]` Un fichero que supera `max-file-size` da 413 (`MaxUploadSizeExceededException`). Además, Tomcat puede cortar la conexión con subidas muy grandes antes de responder (`server.tomcat.max-swallow-size`). Se verifica con una petición real (curl), no solo con MockMvc.
7. `[INFERIDO]` Los móviles pueden grabar en formatos que ADR-0010 no admite: HEIC en fotos y MOV en vídeos del iPhone. Con `accept="image/jpeg,image/png,video/mp4"`, el navegador suele convertir las fotos a JPEG; los vídeos MOV se rechazarán con 422 (deuda D-16).
8. `[CONFIRMADO]` La firma `ftyp` la llevan todos los ficheros ISO-BMFF (HEIC, MOV, audio M4A…), así que no basta por sí sola: se lee también la marca principal (12 bytes en total) y solo se acepta si está en la lista cerrada de la tabla. HEIC (`heic`), MOV (`qt  `) y M4A (`M4A `) enviados como `video/mp4` se rechazan con 422. Quedan fuera `dash` (segmentos de streaming) y `M4V ` (iTunes, `video/x-m4v`). Un MP4 solo de audio con una marca admitida sigue pasando, porque la cabecera no distingue audio de vídeo (deuda D-16).

## Deuda técnica que introduce esta spec

Se registra en `docs/specs/incidents/deuda-tecnica.md`. D-01 añade las excepciones de adjuntos.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-11 | Sin roles: solo el dueño de la incidencia sube, lista y descarga adjuntos; el personal recibe 404 | P1 implemente los roles: permitir al personal subir y descargar | #42 |
| D-12 | Adjuntos en disco local: solo sirve con una instancia del backend | Se despliegue en AWS o con varias instancias: implementación S3 del puerto | — |
| D-13 | El backend no está en `docker-compose.yml`: los ficheros van a `./data/attachments`, sin volumen | Se dockerice el backend: montar un volumen en `urbanpulse.storage.path` | — |
| D-14 | Puede quedar un fichero huérfano si el proceso cae entre la escritura y el commit, o si falla el borrado tras un rollback; no hay limpieza | Haya datos reales: tarea periódica que borre ficheros sin fila | — |
| D-15 | Sin límite de adjuntos por incidencia ni cuota por usuario | Se abra a usuarios reales: fijar un máximo por incidencia | — |
| D-16 | Formatos cerrados a JPEG, PNG y MP4 (ADR-0010): los MOV del iPhone se rechazan, y la detección de MP4 por `ftyp` no distingue MP4 de MOV | Se pruebe con móviles reales: decidir si se admite MOV (con un ADR nuevo) | — |
| D-17 | Los ficheros se sirven tal cual: sin antivirus y sin quitar los metadatos EXIF (que pueden llevar la posición GPS del móvil) | Otras personas puedan ver los adjuntos (roles, #42): quitar EXIF al subir | #42 |

## Preguntas abiertas

Todas resueltas: tamaño máximo de 20 MB (supuesto 1) y subida permitida en todos los estados salvo `REJECTED` y `CLOSED` (supuesto 2). Ninguna bloquea el plan.
