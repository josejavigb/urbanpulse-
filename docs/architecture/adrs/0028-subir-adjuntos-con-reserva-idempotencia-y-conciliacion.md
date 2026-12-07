---
status: proposed
date: 2026-12-06
---

# Subir los adjuntos con reserva previa, idempotencia por fichero y conciliación

Derivado del [DD-005](../../design-docs/DD-005-imagenes-en-servicio-externo.md) (7.2 a 7.6). Spec [incidents/016](../../specs/incidents/016-subida-fiable-de-adjuntos/spec.md), issues #199 y #200.

## Contexto

- Hoy la subida de un adjunto es un solo paso: se escribe el fichero y se guarda la fila. Si la respuesta se pierde o el almacén tarda, el cliente no sabe qué ha pasado y, al reintentar, duplica el adjunto (RF05).
- La foto se guarda con su EXIF, que puede llevar el GPS del móvil. No hay cuotas y los MOV se rechazan.
- El DD-005 (7.2 a 7.6) pide una reserva `PENDING` antes de escribir, una clave por fichero, un 202 si el resultado es incierto, una consulta de la operación, escritura condicional, retirada de EXIF y conciliación.
- **Excepción a la política de reintentos del DD-001.** La escritura del fichero tiene un único intento, de hasta 60 s (2 s para conectar), porque un tiempo de espera puede llegar después de que el almacén haya guardado el objeto (DD-005, 7.4). Los reintentos los decide la conciliación, no el cliente HTTP.
- Criterio medible: repetir la misma subida con la misma clave deja una sola fila y un solo objeto, y ningún fallo del almacén deja un adjunto visible a medias ni un objeto sin fila más de 24 h (más la gracia).

## Opciones consideradas

1. **Subida mediada por el backend con reserva previa,** idempotencia por fichero, 202 y conciliación.
2. **URL prefirmadas directas al almacén.** Descartada: el servidor no puede quitar el EXIF de un fichero que no recibe, se reparten credenciales del proveedor y los permisos por reporte (incluidos alias y separaciones) dejan de estar bajo nuestro control.
3. **Reintento a ciegas,** como en [incidents/013](../../specs/incidents/013-almacenamiento-de-adjuntos/spec.md). Descartada: duplica el adjunto cuando la primera escritura sí llegó.

## Decisión

Opción 1, dentro de `incidents`.

- **Estados:** `PENDING`, `AVAILABLE`, `FAILED` y `EXPIRED` (terminal). El listado y la descarga solo sirven `AVAILABLE`. Las filas anteriores se leen como `AVAILABLE`.
- **Reserva e idempotencia.** Con `Idempotency-Key`, se crea la fila `PENDING` en su propia transacción antes de escribir, con una clave física aleatoria y estable. Restricción única parcial `(uploader_id, incident_id, idempotency_key)`. La fila guarda `received_sha256` (lo recibido) y `sha256` (lo que se envía).
- **Un solo intento de escritura.** Sin reintentos dentro de la petición, con las dos huellas guardadas en la fila.
- **Creación condicional.** El puerto `AttachmentStorage` pasa a "crear si no existe": `store` nunca sustituye un objeto existente y, si ya existe, lo indica sin tocarlo. Gana `inspect(clave)` (existencia, longitud y SHA-256, porque el ETag no basta) y `keysOlderThan(instante)` para la conciliación. Lo cumplen el disco y el doble.
- **Fallo definitivo o incierto.** Un fallo antes de enviar (conexión rechazada) deja la fila `FAILED` y responde 503. Un tiempo de espera o un 5xx tras empezar a enviar deja `PENDING` y responde 202 con `Location` hacia `GET /incidents/{id}/attachment-uploads/{idempotencyKey}`.
- **Reintento con la misma clave:** `AVAILABLE` devuelve el mismo adjunto (201) sin escribir; `PENDING` con el intento en curso da 409 `IDEMPOTENCY_KEY_IN_PROGRESS`; `PENDING` vencido o `FAILED` comprueba el objeto y escribe una vez más si falta; otros bytes dan 409 `IDEMPOTENCY_KEY_REUSED`. El bloqueo de fila no retiene la conexión durante la escritura.
- **Cuotas:** 10 adjuntos `AVAILABLE` o `PENDING` por incidencia y 200 MiB por usuario cada 24 h, con 422 `ATTACHMENT_QUOTA_EXCEEDED` antes de contactar con el almacén. Configurables.
- **Saneado de EXIF.** En JPEG, con una lista de lo que se permite: se conservan APP0 (JFIF), el perfil de color (APP2 `ICC_PROFILE`), APP14 Adobe, los segmentos de la imagen y, si la orientación no es la normal, un APP1 mínimo con solo esa etiqueta; se quitan el resto de APPn (Exif y XMP con el GPS, MPF, IPTC…) y los comentarios, y se descarta lo que venga tras el final de la imagen principal. En PNG se quitan los chunks `eXIf`, `tEXt`, `iTXt` y `zTXt` y lo que venga tras `IEND`. Si la cabecera se reconoce, los metadatos se quitan aunque el fichero esté cortado; solo un fichero cuya cabecera no se puede analizar se guarda tal cual (D-30). Código propio, sin recodificar y sin librerías nuevas. Los vídeos no se sanean (D-28).
- **Conciliación.** Tarea `@Scheduled` idempotente, cada 10 min, con bloqueo de fila saltable. Las reservas `PENDING` con más de 15 min desde el intento se resuelven con `inspect`: coinciden y pasan a `AVAILABLE`, no existe y pasan a `FAILED`, otros bytes y pasan a `FAILED` con registro, sin publicarse nunca. `PENDING` y `FAILED` pasan a `EXPIRED` a las 24 h. Los objetos sin fila viva se borran tras 24 h de gracia. Una escritura tardía nunca sustituye a un objeto publicado ni se puede publicar tras caducar. Los plazos son configurables (`reconcile-after` mayor que el plazo de un intento en curso). Los logs no llevan contenido, EXIF ni secretos.

## Relación con otros ADR

### ADR-0010

Lo **complementa y no lo sustituye**, salvo en un punto. **Modifica la lista de formatos admitidos del [0010](0010-almacenamiento-de-adjuntos-tras-un-puerto.md): añade `video/quicktime` (MOV) comprobando su cabecera real (`ftyp` con la marca `qt  `).** El resto del 0010 sigue vigente: el puerto, el disco como adaptador, los metadatos en la base de datos, el nombre generado y la descarga mediada. No se reescribe. El ADR que lo sustituya por S3 irá aparte.

### ADR-0026

Esta es su **primera aplicación** y fija lo que el [0026](0026-repetir-operaciones-con-idempotency-key.md) delega en la primera spec: la tabla, la limpieza y cuánto se guarda la clave.

- **Dónde y cuánto:** la clave vive en la propia fila de `attachments`, con una restricción única permanente: no caduca, y reutilizarla con otros bytes da siempre 409. No es una desviación: es el plazo que el 0026 deja a la primera spec ("24 horas, como propuesta").

Desviaciones declaradas:

- **a) La cabecera es opcional** en esta operación. Sin ella, la subida se comporta como en incidents/013 (sin reserva y sin 400), para no romper el frontend hasta que la envíe. Queda como deuda D-31: se hará obligatoria con 400 cuando el frontend la envíe.
- **b) La respuesta no se guarda.** Se reconstruye desde la fila.
- **c) Se añade 409 `ATTACHMENT_UPLOAD_EXPIRED`** para una reserva caducada, que el 0026 no contempla.

Se pide revisión de Nacho (@IgnacioUMA) como dueño del 0026. Sin su visto bueno no se integra.

## Consecuencias

- (+) Un reintento nunca duplica el adjunto, y un fallo del almacén no pierde el alta ni las fotos ya subidas.
- (+) El EXIF y el GPS no llegan al almacén. Se admite MOV.
- (+) El puerto ya tiene lo que necesita un S3 real (escritura condicional, comprobación con SHA-256 y listado).
- (−) La tabla `attachments` crece con columnas y estados, y hay una tarea periódica que mantener.
- (−) Se lee el fichero entero, original y saneado, en memoria (unos 40 MiB por subida simultánea, acotado por el límite de multipart).
- (−) La cuota no es estricta con subidas simultáneas.
- (−) Los metadatos de vídeo no se sanean y no hay antivirus ni cuarentena (deuda).
- Criterio para revisar la decisión: si la conciliación deja más de un 1 % de reservas `PENDING` sin resolver tras 15 min en la demo, o la memoria por subida satura el servidor, se revisa (streaming o *Bulkhead*, DD-005 7.4).

## Verificación

- `AttachmentStorageContractTest` (ampliado, para el disco y el doble): creación condicional, `inspect` y `keysOlderThan`.
- `AttachmentUploadIntegrationTest`: misma clave y mismos o distintos bytes, en curso, caducada, 201 y 202, y los cuatro fallos de #200 (conexión rechazada, tiempo agotado antes y después de guardar, recuperación).
- `AttachmentReconciliationIntegrationTest`: los tres estados de salida, huérfanos, escrituras tardías e idempotencia de la tarea.
- `PhotoMetadataStripperTest`: JPEG y PNG sin EXIF ni GPS, píxeles y orientación conservados, ficheros no analizables sin cambios.
- `AttachmentQuotaTest`: límites por incidencia y por usuario.
- `ModularityTests` y `OpenApiContractTest` en verde; evidencia por escenario en `verificacion.md` de la spec.
