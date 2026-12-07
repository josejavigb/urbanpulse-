---
estado: implementada        # borrador | aprobada | implementada
modulo: incidents
rf: [RF05]
autor: Fernando Pinilla Molina
fecha: 2026-12-06
---

# 016 · Subida fiable de adjuntos: reserva, idempotencia, saneado y recuperación

[#199](https://github.com/josejavigb/urbanpulse-/issues/199) y [#200](https://github.com/josejavigb/urbanpulse-/issues/200) · V1-14 · Q7 · R3.

Sigue el [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md) (§7.2 a §7.5) y el [ADR-0026](../../../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md). Se apoya en [incidents/013](../013-almacenamiento-de-adjuntos/spec.md) (#198, PR #291), que aporta la ubicación por adjunto, el contrato `AttachmentStorage` y el proveedor simulado.

## Objetivo

Hoy cada subida es un solo paso: se escribe el fichero y se guarda la fila. Si la respuesta se pierde o el almacén tarda, el cliente no sabe qué ha pasado y, al reintentar, puede duplicar el adjunto. Además, la foto se guarda con su EXIF (que puede llevar el GPS del móvil), no hay cuotas y los MOV se rechazan.

Esta spec convierte la subida en una **operación idempotente con reserva previa**, como propone el DD-005:

- una fila `PENDING` antes de escribir;
- una clave por fichero;
- un 201 si se confirma, o un 202 si el resultado es incierto;
- una consulta de la operación sin reenviar el fichero;
- una conciliación que deja cada reserva en un estado final.

Además añade el saneado de EXIF, las cuotas y la política de MOV. La recuperación ante fallos del proveedor se demuestra con el doble de `incidents/013`.

## Alcance

- **Incluye:**
  - **ADR-0028, derivado del DD-005** (con la skill `adr`): subida mediada por el backend, con reserva, idempotencia por fichero, 202 y conciliación. Complementa los ADR 0010 y 0026.
    - No sustituye todavía al 0010, salvo en su lista de formatos, que amplía con MOV (decisión 4).
    - Declara las desviaciones del 0026 (decisión 2 y aclaración 2).
  - **Reserva y estados del adjunto:** `PENDING`, `AVAILABLE`, `FAILED` y `EXPIRED`. Restricción única por autor, incidencia y clave.
  - **`Idempotency-Key` opcional en la subida y consulta de la operación.**
  - **Saneado de EXIF y de los metadatos de localización de las fotos**, antes de calcular la huella y de enviar.
  - **Cuotas por incidencia y por usuario** (D-15).
  - **Admitir MOV** (D-16).
  - **Conciliación periódica** de reservas pendientes y objetos huérfanos (D-14).
  - **Pruebas de fallo del proveedor** con el doble de `incidents/013` (#200).
  - La deuda (D-14 a D-17), el CHANGELOG y el contrato OpenAPI.
- **Fuera de alcance:**
  - el adaptador S3 real y SeaweedFS o MinIO en Compose: van en el ADR que sustituya al 0010, en una PR posterior de #198;
  - el antivirus o la cuarentena: se documentan aparte, como pide #199;
  - la migración de los ficheros existentes al nuevo almacén (DD-005 §9.2);
  - los cambios de pantalla: el frontend sigue subiendo sin la cabecera (decisión 2);
  - los permisos por asignación (#192, `incidents/011`): se mantiene `incidents/008`.

## Contrato (ADR-0008 y ADR-0026)

| Método y ruta | Cambio |
|---|---|
| `POST /api/v1/incidents/{id}/attachments` | Admite la cabecera opcional `Idempotency-Key` (UUID). Si no es un UUID, responde 400 `MALFORMED_REQUEST`.<br>• **Sin cabecera**, todo sigue igual que en `incidents/013`: 201 si se confirma, y 503 sin fila nueva si el almacén falla (aclaración 4).<br>• **Con cabecera:**<br>— **201** con `AttachmentResponse` si el objeto queda confirmado. El esquema del 201 no cambia.<br>— **202** con `AttachmentUploadResponse` (`idempotencyKey`, `status: PENDING`) y la cabecera `Location` hacia la consulta de la operación, si el resultado es incierto (decisión C5).<br>— Repetir la clave con los mismos bytes devuelve lo mismo que la primera vez, sin volver a escribir.<br>— Repetirla con otros bytes: **409 `IDEMPOTENCY_KEY_REUSED`**.<br>— Repetirla mientras la primera petición sigue en curso: **409 `IDEMPOTENCY_KEY_IN_PROGRESS`** (aclaración 1).<br>— Repetirla cuando la reserva ya ha caducado: **409 `ATTACHMENT_UPLOAD_EXPIRED`**; hay que usar otra clave (decisión C2).<br>• **Con o sin cabecera**, una cuota superada da **422 `ATTACHMENT_QUOTA_EXCEEDED`** antes de contactar con el almacén.<br>• Se mantienen 401, 403, 404, 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`, 413, 422 `ATTACHMENT_TYPE_NOT_ALLOWED` y 503 `ATTACHMENT_STORAGE_UNAVAILABLE`. |
| `GET /api/v1/incidents/{id}/attachment-uploads/{idempotencyKey}` (nuevo) | Estado de la operación del usuario actual:<br>• `PENDING`;<br>• `AVAILABLE`, con el `AttachmentResponse`;<br>• `FAILED`, con `code: ATTACHMENT_UPLOAD_FAILED`, que indica reenviar con la misma clave (decisión C3);<br>• `EXPIRED`.<br>Si es de otro usuario o la clave no existe, responde **404 `ATTACHMENT_UPLOAD_NOT_FOUND`**. Solo lee; nunca concilia. |
| `GET /api/v1/incidents/{id}/attachments` y la descarga | Solo listan y sirven adjuntos `AVAILABLE`. |

`docs/api/openapi.json` se regenera.

## Diseño (pautas; el detalle lo fija el plan)

- **Reserva (solo con `Idempotency-Key`).** `AttachmentService.upload` sigue estos pasos:
  1. Valida el acceso, el tipo real, el tamaño y la cuota.
  2. Sanea la foto.
  3. Calcula la huella de lo recibido (`received_sha256`) y la de lo que se enviará (`sha256`).
  4. Crea la fila `PENDING`, con una clave física aleatoria y estable, en su propia transacción.
  5. Escribe en el almacén con **un único intento**. Es una excepción a la política de reintentos del DD-001, ya recogida en el §7.4.
  6. Marca la fila `AVAILABLE` si la escritura se confirma y las huellas coinciden.

  Si la escritura falla de forma definitiva, la fila queda `FAILED` y la respuesta es 503. Si el resultado es incierto (tiempo de espera agotado o error 5xx del proveedor), queda `PENDING` y la respuesta es 202.
- **Sin `Idempotency-Key`**, la subida no crea reserva: escribe y guarda la fila en una sola transacción, como en `incidents/013`. También sanea la foto y aplica la cuota.
- **Dónde vive la clave (aclaración 2).** En la propia fila de `attachments` (`idempotency_key`, `received_sha256`, `status`, `attempted_at` y `expires_at`), con una restricción única permanente. No se guarda la respuesta HTTP: se reconstruye desde la fila. La clave no caduca: reutilizarla con otros bytes da siempre 409. Es la tabla, la limpieza y el plazo de guarda que el ADR-0026 deja a la primera spec que lo aplique, así que no es una desviación de ese ADR.
- **Creación condicional.** El puerto `AttachmentStorage` pasa a "crear si no existe" (`store` no sustituye nunca un objeto existente) y gana "comprobar el objeto" (existencia, longitud y huella) y "listar las claves anteriores a un instante", para la conciliación. Las cumplen el disco y el doble, y se añaden al contrato de `incidents/013`.
- **Reintento con la misma clave:**

  | Estado | Huella | Respuesta |
  |---|---|---|
  | `AVAILABLE` | Igual | 201 con el mismo adjunto, sin escribir |
  | `PENDING` con el intento en curso | Igual | 409 `IDEMPOTENCY_KEY_IN_PROGRESS` |
  | `PENDING` con el intento vencido | Igual | Primero se comprueba el objeto. Si existe y coincide, pasa a `AVAILABLE`. Si no existe, se reenvía una vez con la misma clave física. Si sigue incierto, 202 |
  | `FAILED` | Igual | Se reintenta sobre la misma reserva |
  | `EXPIRED` | Igual | 409 `ATTACHMENT_UPLOAD_EXPIRED` |
  | Cualquiera | Distinta | 409 `IDEMPOTENCY_KEY_REUSED` |

  La huella distinta se comprueba primero: con otros bytes la respuesta es siempre `IDEMPOTENCY_KEY_REUSED`, sea cual sea el estado (ADR-0026). El intento en curso se mide desde `attempted_at` (decisión C1).
- **Saneado:**
  - JPEG, sin recodificar y con una lista de lo que se permite: se conservan APP0 (JFIF), el perfil de color (APP2 `ICC_PROFILE`), APP14 Adobe y los segmentos de la imagen. Se quitan el resto de APPn (Exif y XMP con el GPS, MPF, IPTC…) y los comentarios, y se descarta todo lo que venga tras el final de la imagen principal: ahí guardan los móviles las imágenes secundarias, con su propio EXIF. Si la foto tenía una orientación distinta de la normal, se conserva solo esa etiqueta en un APP1 mínimo, para que no se vea girada (decisión C4).
  - PNG: se quitan los chunks `eXIf` y los de texto con metadatos (`tEXt`, `iTXt` y `zTXt`), y se descarta lo que venga tras `IEND`.
  - La huella del objeto es la de los bytes saneados.
  - Si la cabecera se reconoce pero el fichero está cortado, se quitan igualmente los metadatos y se conserva el resto tal cual. Solo se guarda tal cual un fichero cuya cabecera no se puede analizar (queda como deuda).
  - Los vídeos no se sanean y queda como deuda (decisión 4).
- **Conciliación.** Una tarea programada (`@Scheduled`, idempotente, con bloqueo de fila) revisa las reservas `PENDING` antiguas:
  - si el objeto está y coincide, pasa a `AVAILABLE`;
  - si no está, pasa a `FAILED`;
  - si hay otros bytes, pasa a `FAILED` y se registra, sin publicarse nunca;
  - las reservas `PENDING` y `FAILED` pasan a `EXPIRED` cuando vence el plazo.

  Los objetos sin una fila viva se borran tras un plazo de gracia, excluyendo las cargas activas. Nunca se reasigna una clave física. Los logs no incluyen contenido, EXIF ni secretos.
- **Pruebas de fallo (#200).** Con el doble de `incidents/013` se inyectan cuatro situaciones:
  - fallo de conexión;
  - tiempo de espera agotado después de guardar los bytes;
  - tiempo de espera agotado antes de guardarlos;
  - recuperación del proveedor.

  La evidencia y los residuos se documentan en `docs/specs/incidents/016-subida-fiable-de-adjuntos/verificacion.md`.

## Criterios de aceptación

1. **Alta y primera foto se conservan.** **Dada** una incidencia con una foto `AVAILABLE`, **cuando** la segunda subida queda incierta (el doble guarda los bytes y agota el tiempo), **entonces**:
   - la respuesta es 202 con `PENDING`;
   - la incidencia y la primera foto no cambian;
   - el listado solo muestra la primera.
2. **Consulta sin reenviar.** **Dado** el caso 1, **cuando** el autor consulta `attachment-uploads/{clave}` después de la conciliación, **entonces** recibe `AVAILABLE` con el adjunto, sin haber enviado el fichero otra vez. Otro ciudadano recibe 404 con la misma clave.
3. **Reintento sin duplicar.**
   - **Dado** un adjunto `AVAILABLE`, **cuando** se repite la subida con la misma clave y los mismos bytes, **entonces** devuelve el mismo adjunto y el número de filas y objetos no cambia.
   - Con otros bytes, devuelve 409 `IDEMPOTENCY_KEY_REUSED` y no se escribe nada.
   - Mientras la primera petición sigue en curso, devuelve 409 `IDEMPOTENCY_KEY_IN_PROGRESS`.
4. **Envío interrumpido antes de guardar.** **Dado** un fallo de conexión antes de escribir el objeto, **cuando** se reintenta con la misma clave, **entonces** se crea un único objeto con la clave física de la reserva y la fila pasa a `AVAILABLE`.
5. **Escritura tardía.** **Dada** una reserva ya `AVAILABLE` o caducada, **cuando** llega una escritura tardía con otra huella, **entonces** no sustituye al objeto publicado y no se puede publicar.
6. **Conciliación.**
   - Una reserva `PENDING` con su objeto correcto pasa a `AVAILABLE`.
   - Una sin objeto pasa a `FAILED`, y a `EXPIRED` tras el plazo.
   - Un objeto sin fila más antiguo que el plazo de gracia se borra.
   - No se tocan las reservas activas ni los objetos referenciados.
   - Ejecutar la tarea dos veces deja el mismo estado.
7. **EXIF.** **Dada** una JPEG y una PNG con GPS en sus metadatos, **cuando** se suben, **entonces**:
   - el objeto guardado y la descarga no contienen esos metadatos;
   - la imagen se ve igual: los píxeles coinciden;
   - la huella guardada es la de los bytes saneados.
8. **Cuotas.** Superar el máximo por incidencia o por usuario responde 422 `ATTACHMENT_QUOTA_EXCEEDED` antes de contactar con el almacén. Las reservas `FAILED` y `EXPIRED` no cuentan.
9. **MOV.** Un MOV válido se acepta como `video/quicktime`. Un tipo no admitido sigue dando 422 `ATTACHMENT_TYPE_NOT_ALLOWED`. Lo comprueban ficheros de prueba reales y pequeños.
10. **Sin regresión.**
    - Siguen en verde las specs 005, 008 y 013, el contrato `AttachmentStorageContractTest` (ampliado), `ModularityTests`, `OpenApiContractTest` (con el snapshot regenerado), `VolumeDataIntegrationTest` y `./mvnw -B verify`.
    - Los adjuntos anteriores, que no tienen reserva, se leen como `AVAILABLE`.

## Eventos (ADR-0004)

Ninguno nuevo.

## Datos (ADR-0005)

Una migración nueva sobre `attachments`:

- `status`, con `AVAILABLE` para las filas existentes;
- `idempotency_key`, que admite nulo para las filas antiguas y las subidas sin cabecera;
- `received_sha256`;
- `attempted_at`, el inicio del intento actual (decisión C1);
- `expires_at`;
- `content_type` admite `video/quicktime`;
- una restricción única `(uploader_id, incident_id, idempotency_key)` donde la clave no es nula;
- un índice para que la conciliación encuentre las reservas `PENDING` antiguas, y otro para la cuota diaria por usuario.

No se edita ninguna migración integrada.

## Impacto en otros módulos

- **Frontend:** el detalle (P5) y la nueva incidencia (P2) siguen funcionando sin la cabecera (decisión 2). Si se decide enviarla, irá en otra PR de frontend.
- **P1 (Nacho):** usa el ADR-0026, que sigue en `proposed`. Esta spec es su primera aplicación y el ADR-0028 declara las desviaciones. Se le pide revisión.
- **DD-007:** no nombra métricas de subida ni de conciliación. Los recuentos de la conciliación se registran en el log; las métricas, si se piden, irán con el DD-007.

## Deuda técnica

Al cerrar se actualizan D-14, D-15, D-16 y D-17, y se abren dos deudas nuevas: los metadatos de vídeo sin sanear y el antivirus o la cuarentena, que se documentan aparte.

## Supuestos

- `[CONFIRMADO]` El DD-005 se validó el 1/12. Fija la reserva `PENDING`, la clave única por autor, reporte y clave, el 202, la consulta de la operación, la creación condicional, la retirada de EXIF y un solo intento de escritura.
- `[CONFIRMADO]` El ADR-0026 (`Idempotency-Key`) está en `proposed` y nombra la subida de adjuntos como primera operación.
- `[CONFIRMADO]` `incidents/013` (PR #291) ya está en `develop`, con `storage_location`, el contrato del puerto y el doble.
- `[INFERIDO]` Con el disco local, el resultado incierto casi nunca se da en la práctica. Por eso las pruebas de #200 usan el doble, sin claves reales.

## Decisiones

Respuestas de Fernando, 2026-12-06.

1. **Alcance:** #199 y #200 van juntas, con el ADR-0028. Comparten la reserva y la conciliación, y #200 son las pruebas de esa misma lógica.
2. **`Idempotency-Key` opcional.** Sin ella, la subida se comporta como en `incidents/013`, sin consulta ni recuperación. El frontend empezará a enviarla en otra PR, así que no se rompen la nueva incidencia ni el detalle de P5. Es una desviación del ADR-0026 (400 sin cabecera), declarada en el ADR-0028 y registrada como deuda D-31: se hará obligatoria con 400 cuando el frontend la envíe.
3. **Cuotas:** como máximo 10 adjuntos `AVAILABLE` o `PENDING` por incidencia y 200 MiB por usuario en 24 h, con 422 `ATTACHMENT_QUOTA_EXCEEDED`. Los dos valores son configurables. Diez adjuntos de hasta 20 MiB suman 200 MiB por incidencia, y 200 MiB al día dan para unos diez ficheros grandes por usuario.
4. **MOV:** se acepta `video/quicktime` comprobando su cabecera real (`ftyp` con la marca `qt  `), igual que MP4. El ADR-0028 modifica expresamente la lista de formatos del ADR-0010. Los metadatos de los vídeos no se sanean y quedan como deuda.
5. **EXIF:** código propio y pequeño que recorre los segmentos JPEG y los chunks PNG, sin recodificar y sin librerías nuevas.
6. **Plazos de la conciliación:** la tarea se ejecuta cada 10 minutos. Revisa las reservas `PENDING` a partir de 15 minutos desde el intento y las caduca (`EXPIRED`) a las 24 horas. Un objeto sin fila se borra tras 24 horas de gracia. Todo es configurable.
7. **Issues:** la PR lleva `Closes #199` y `Closes #200`. El antivirus queda documentado aparte y el adaptador real sigue en #198.

**Aclaraciones** sobre el ADR-0026, el ADR-0010 y `incidents/013`:

1. Se cumple el `409 IDEMPOTENCY_KEY_IN_PROGRESS` del ADR-0026.
2. La clave se guarda en la fila de `attachments`, sin caducidad, y la respuesta se reconstruye desde la fila.
3. Admitir MOV modifica la lista de formatos del ADR-0010.
4. Sin clave, el comportamiento es el de `incidents/013`, y sus tests no cambian.

**Huecos que cerró el diseño:**

- **C1:** el inicio del intento se guarda en la columna `attempted_at`.
- **C2:** `EXPIRED` es terminal; repetir esa clave da 409 `ATTACHMENT_UPLOAD_EXPIRED`.
- **C3:** una operación `FAILED` lleva un único código, `ATTACHMENT_UPLOAD_FAILED`, sin guardar la causa.
- **C4:** de la foto se conserva solo la orientación, en un APP1 mínimo sin GPS.
- **C5:** el 202 lleva la cabecera `Location` hacia la consulta de la operación, sin campo de enlace en el cuerpo.
