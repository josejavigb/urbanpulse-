---
estado: implementada         # borrador | aprobada | implementada
modulo: incidents
rf: [RF05, RF02]
autor: Fernando Pinilla Molina
fecha: 2026-12-04
---

# 013 · Contrato del almacenamiento de adjuntos con un proveedor simulado

[#198](https://github.com/josejavigb/urbanpulse-/issues/198) · F2 · Q7. Amplía [incidents/005](../005-adjuntos/spec.md) siguiendo el [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md). No sustituye el [ADR-0010](../../../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md).

## Objetivo

Hoy cada adjunto vive en el disco del backend y el código da por hecho que solo existe ese almacén. El DD-005 propone llevar los ficheros nuevos a un almacén de objetos privado, pero su ADR aún no está aprobado. Esta spec prepara todo lo que no depende de esa decisión y lo demuestra en el CI con un proveedor simulado.

1. Un **contrato del puerto `AttachmentStorage`** que cumple el disco actual y que cumplirá cualquier proveedor futuro.
2. Cada adjunto **recuerda dónde está guardado**. Los adjuntos anteriores se siguen leyendo del disco aunque los nuevos vayan a otro almacén.
3. La **autorización no depende del almacén**: un ciudadano ajeno recibe 404 se lea de donde se lea.
4. **Si falla la subida de un fichero después del alta,** la incidencia y los adjuntos anteriores se conservan, el cliente recibe un error reconocible y puede repetir solo ese fichero.

## Alcance

- **Incluye:**
  - el contrato del puerto como batería de tests común;
  - la ubicación de cada adjunto, con su migración Flyway;
  - la lectura según esa ubicación;
  - un error propio cuando el almacén no está disponible;
  - el proveedor simulado, solo en los tests;
  - la deuda y el CHANGELOG.
- **Fuera de alcance:**
  - **Adaptador S3, SeaweedFS y configuración del proveedor real:** dependen del ADR derivado del DD-005.
  - **`Idempotency-Key`, la reserva `PENDING` y la consulta de una operación cuyo resultado se perdió:** #199.
  - **Resultado de escritura incierto, timeouts, conciliación e inyección de fallos de extremo a extremo:** #200.
  - **Cuotas, MOV, EXIF, antivirus y huérfanos:** #199 (D-14 a D-17).
  - **Copiar los ficheros existentes al almacén nuevo (migración de datos):** DD-005 §9, con el ADR.
  - **Acceso del personal por asignación:** #192, spec `incidents/011` en la PR #265. Esta spec conserva la regla vigente de la spec 008.
  - **Cambios de pantalla.** El reintento desde el detalle ya existe (spec `frontend/004`) y la vista previa de #281 lo recorre con datos simulados.

## Contrato (ADR-0008)

No cambian las rutas, los parámetros ni los DTO. Solo se añade una respuesta de error a la subida y a la descarga.

| Método y ruta | Qué cambia |
|---|---|
| `POST /api/v1/incidents/{id}/attachments` | Nuevo error **503 `ATTACHMENT_STORAGE_UNAVAILABLE`** (ProblemDetail) si el almacén falla al escribir. No se guardan metadatos ni se toca la incidencia. El resto de respuestas (201, 401, 403, 404, 409, 413, 422) no cambia |
| `GET /api/v1/attachments/{attachmentId}/content` | Nuevo error **503 `ATTACHMENT_STORAGE_UNAVAILABLE`** si el almacén del adjunto no responde. Un ciudadano ajeno sigue recibiendo **404 `ATTACHMENT_NOT_FOUND`** antes de consultar el almacén |

El 503 añade una respuesta a las dos operaciones del contrato OpenAPI. Hoy el contrato de adjuntos solo declara el 200 y el 201, sin errores, así que el 503 se declara con `@ApiResponse` en `AttachmentController` (como en `lifecycle/web/AssignmentController`) y `docs/api/openapi.json` se regenera (`OpenApiContractTest` falla si no coincide). El diff solo debe añadir esas dos respuestas.

## Diseño

- **Puerto.** `AttachmentStorage` conserva `store`, `load` y `delete` y añade `location()`, la ubicación que sirve. Su contrato se fija con una batería abstracta de tests (`AttachmentStorageContractTest`) que ejecutan el adaptador de disco y el doble:
  - guardar y leer los mismos bytes con el SHA-256 correcto;
  - leer una clave inexistente da `AttachmentContentMissingException` (decisión 5): no es una `DomainException`, así que la descarga responde 500 `INTERNAL_ERROR` sin detalles. Es una inconsistencia del servidor que no se debe reintentar, a diferencia del 503;
  - borrar es idempotente;
  - no se puede escribir fuera del espacio de claves;
  - un fallo del almacén al escribir, leer o borrar se traduce en `AttachmentStorageUnavailableException` (un `DomainException` 503 `ATTACHMENT_STORAGE_UNAVAILABLE`), no en `IOException` ni en `UncheckedIOException`;
  - **`load` abre el flujo dentro de la propia llamada.** Hoy `LocalFileSystemAttachmentStorage.load` devuelve un `PathResource` perezoso (`LocalFileSystemAttachmentStorage.java:46`) y `AttachmentController.download` responde 200 con él (`AttachmentController.java:73-82`): un fallo al leer saldría con la cabecera 200 ya enviada. El contrato exige que el fallo se detecte antes de responder: `load` comprueba que el contenido se puede abrir y, si no, lanza `AttachmentStorageUnavailableException`. El `Resource` devuelto sigue siendo releíble para que Spring atienda `Range`. Un fallo a mitad de la transferencia, con el 200 ya enviado, queda fuera (#200).
- **Ubicación del adjunto.**
  - Nueva columna `storage_location` en `attachments`, con los valores `LOCAL` y `OBJECT`.
  - Las filas existentes reciben `LOCAL` en la propia migración.
  - El enumerado vive en `incidents.domain`.
- **Selección del almacén.**
  - Un componente de `incidents.storage` (`AttachmentStorageSelector`) elige el adaptador por ubicación, de forma explícita. La escritura usa el almacén configurado como activo (`urbanpulse.storage.active-location`, por defecto `LOCAL`) y la lectura usa el de la fila.
  - En la aplicación solo hay disco, así que el activo es `LOCAL` y el comportamiento visible no cambia.
  - **El rollback del alta y el borrado usan la `storage_location` con la que se escribió.** Hoy `AttachmentService.upload` borra con `storage.delete(storageKey)` sin saber en qué almacén escribió (`AttachmentService.java:69-79`). La subida guarda la ubicación del adaptador que escribió y el borrado posterior va a ese mismo adaptador, aunque el activo cambie entre medias.
- **Proveedor simulado.**
  - `InMemoryObjectAttachmentStorage`, solo en `src/test`. Simula un almacén de objetos privado: claves opacas, creación condicional (no sobrescribe un objeto existente) y fallos que el test puede provocar en `store`, `load` y `delete`.
  - En los tests de integración se registra como almacén `OBJECT` activo.
- **Fallo al subir.**
  - Si `store` falla, `AttachmentService.upload` no guarda la fila y responde 503 `ATTACHMENT_STORAGE_UNAVAILABLE`.
  - La transacción del alta ya se confirmó en su propia petición, así que no se ve afectada.
  - Repetir el mismo fichero en otra petición crea un único adjunto nuevo. Evitar el duplicado cuando el primer intento sí se guardó es cosa de #199 y #200.

## Criterios de aceptación

Cada criterio tiene al menos un test.

1. **Contrato del puerto.**
   - **Dado** el adaptador de disco y el proveedor simulado, **cuando** se ejecuta `AttachmentStorageContractTest`, **entonces** ambos cumplen los mismos casos: ida y vuelta de bytes con su SHA-256, clave inexistente (`AttachmentContentMissingException`), borrado idempotente, claves fuera del espacio permitido y fallo del almacén traducido a `AttachmentStorageUnavailableException`, incluido el fallo de `load` detectado dentro de la propia llamada y no al leer el `Resource`.
   - El test actual del adaptador de disco se conserva.
2. **Adjuntos existentes.** **Dada** una base de datos migrada con adjuntos anteriores, **entonces** todos tienen `storage_location = LOCAL` y se siguen descargando con los mismos bytes y el mismo SHA-256.
3. **Lectura de anteriores y nuevos.** **Dado** el almacén activo `OBJECT` (proveedor simulado) y un adjunto anterior en `LOCAL`, **cuando** se sube un adjunto nuevo a la misma incidencia, **entonces**:
   - el nuevo queda en `OBJECT`;
   - el listado devuelve los dos;
   - cada descarga lee de su almacén y coincide en bytes y SHA-256.
4. **Denegación a terceros.** **Dado** un adjunto en `LOCAL` y otro en `OBJECT`, **cuando** los pide otro ciudadano, **entonces** recibe 404 `ATTACHMENT_NOT_FOUND` en los dos y el almacén no llega a consultarse. El dueño y el personal autorizado por la spec 008 los descargan.
5. **Fallo al subir tras el alta.** **Dada** una incidencia con un adjunto ya guardado y el proveedor simulado preparado para fallar en `store`, **cuando** se sube un segundo fichero, **entonces**:
   - la respuesta es 503 `ATTACHMENT_STORAGE_UNAVAILABLE` con ProblemDetail y `requestId`;
   - la incidencia sigue igual;
   - el primer adjunto sigue disponible;
   - no se guarda ninguna fila nueva.
6. **Reintento solo del fichero fallido.** **Dado** el caso anterior, **cuando** el almacén vuelve a responder y se repite la subida del segundo fichero, **entonces**:
   - se crea un único adjunto nuevo;
   - la incidencia y el primer adjunto no se repiten ni cambian;
   - el listado muestra exactamente dos.
7. **Almacén caído al descargar.** **Dado** un adjunto en `OBJECT` y el proveedor simulado sin responder a `load`, **cuando** el dueño lo descarga, **entonces** recibe 503 `ATTACHMENT_STORAGE_UNAVAILABLE` con ProblemDetail y `requestId`, nunca un 500 ni un cuerpo vacío con 200. El fallo se produce en `load`, antes de enviar la cabecera (criterio 1).
8. **Sin regresión.**
   - Siguen en verde los tests de la spec 005 y la 008, `ModularityTests`, `OpenApiContractTest` (con el snapshot regenerado si cambia) y la suite completa (`./mvnw -B verify`).
   - El rollback del alta sigue borrando el fichero, y lo borra del almacén y con la `storage_location` con que se escribió (con el activo `OBJECT` borra del doble, no del disco).

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

- **Migración nueva:** `V202612051810__incidents_add_attachment_storage_location.sql`, posterior a la última de develop (`V202612051200`) y a `V202612051800` (PR #292, spec `incidents/015`), que añade `storage_location varchar(16) not null default 'LOCAL'` con un `check` de los valores permitidos.
- No se edita ninguna migración integrada.
- `ddl-auto: validate` tiene que seguir arrancando.

## Impacto en otros módulos

- Ninguno en el código.
- Contrato: un código de error nuevo en dos rutas de P2 y `docs/api/openapi.json` regenerado. El frontend ya muestra cualquier `code` desconocido con `messageForError`. Si se quiere un texto propio, va en una issue aparte de frontend.

## Deuda técnica (`docs/specs/incidents/deuda-tecnica.md`)

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen (spec) | Estado |
|---|---|---|---|---|---|---|---|
| D-24 (nueva) | El almacén `OBJECT` solo existe como doble de pruebas; en la aplicación el activo sigue siendo `LOCAL` | El adaptador real depende del ADR derivado del DD-005, aún sin escribir | El contrato del puerto se prueba solo contra un doble y puede no reflejar a SeaweedFS o S3 | Se apruebe el ADR derivado del DD-005 | Adaptador real que cumpla el mismo `AttachmentStorageContractTest` contra SeaweedFS o S3 en Testcontainers (#198 o la issue siguiente) | spec 013 | Abierta |
| D-12 (se actualiza) | El código ya permite otro almacén, pero en la aplicación los adjuntos siguen en disco local | Igual que D-24 | Con varias instancias o en AWS los ficheros no se comparten | Igual que D-24 | Igual que D-24 | spec 005 y 013 | Abierta |

D-24 está libre: el último ID de `docs/specs/incidents/deuda-tecnica.md` en `develop` es D-23.

## Supuestos

- `[CONFIRMADO]` El DD-005 fue validado por el profesor el 1/12. Su ADR aún no existe y el ADR-0010 sigue aceptado.
- `[CONFIRMADO]` Las subidas son peticiones independientes del alta (spec `frontend/006`): repetir una no repite la incidencia.
- `[CONFIRMADO]` La descarga ya responde 404 a un ciudadano ajeno antes de leer el fichero (`AttachmentService.loadContent`).
- `[CONFIRMADO]` `AttachmentStorage.load` devuelve un `Resource` y el adaptador de disco un `PathResource` perezoso; el controlador responde 200 con él sin abrirlo (`AttachmentController.java:73-82`).
- `[INFERIDO]` Hoy un fallo de escritura acaba como `UncheckedIOException` y 500 `INTERNAL_ERROR`. Lo confirma el test del paso 1 antes de cambiarlo.

## Decisiones

Respuestas de Fernando, 2026-12-04.

1. **Cómo sabe cada adjunto dónde vive:** columna `storage_location` y selección explícita del adaptador por adjunto (DD-005 §7.3). Permite migrar y volver atrás fila a fila, y evita leer dos veces o confundir un fichero perdido con uno antiguo.
2. **Código del fallo de almacén:** 503 `ATTACHMENT_STORAGE_UNAVAILABLE` en la subida y en la descarga. Es reintentable y el cliente lo distingue de un 500.
3. **Proveedor simulado:** vive solo en `src/test`. La aplicación no carga código de pruebas ni adelanta nada al ADR.
4. **Enlace con la issue:** la PR usa `Refs #198`. El adaptador real necesita el ADR derivado del DD-005, así que la issue sigue abierta.
5. **Fichero perdido en un almacén disponible:** `load` lanza `AttachmentContentMissingException` y la descarga responde 500 `INTERNAL_ERROR`. No es reintentable, así que no comparte el 503; tampoco 404, que se confundiría con el de terceros. No cambia el contrato OpenAPI. Decidido por Fernando el 2026-12-05.
