---
estado: borrador        # borrador | aprobada | implementada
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

`docs/api/openapi.json` se regenera si el snapshot cambia.

## Diseño

- **Puerto.** `AttachmentStorage` conserva `store`, `load` y `delete`. Su contrato se fija con una batería abstracta de tests (`AttachmentStorageContractTest`) que ejecutan el adaptador de disco y el doble:
  - guardar y leer los mismos bytes con el SHA-256 correcto;
  - leer una clave inexistente da un error identificable;
  - borrar es idempotente;
  - no se puede escribir fuera del espacio de claves;
  - un fallo del almacén se traduce en `AttachmentStorageUnavailableException`, no en `IOException` ni en `UncheckedIOException`.
- **Ubicación del adjunto.**
  - Nueva columna `storage_location` en `attachments`, con los valores `LOCAL` y `OBJECT`.
  - Las filas existentes reciben `LOCAL` en la propia migración.
  - El enumerado vive en `incidents.domain`.
- **Selección del almacén.**
  - Un componente de `incidents.storage` elige el adaptador por ubicación. La escritura usa el almacén configurado como activo y la lectura usa el de la fila.
  - En la aplicación solo hay disco, así que el activo es `LOCAL` y el comportamiento visible no cambia.
- **Proveedor simulado.**
  - `InMemoryObjectAttachmentStorage`, solo en `src/test`. Simula un almacén de objetos privado: claves opacas, creación condicional (no sobrescribe un objeto existente) y fallos que el test puede provocar en `store`, `load` y `delete`.
  - En los tests de integración se registra como almacén `OBJECT` activo.
- **Fallo al subir.**
  - Si `store` falla, `AttachmentService.upload` no guarda la fila y responde 503.
  - La transacción del alta ya se confirmó en su propia petición, así que no se ve afectada.
  - Repetir el mismo fichero en otra petición crea un único adjunto nuevo. Evitar el duplicado cuando el primer intento sí se guardó es cosa de #199 y #200.

## Criterios de aceptación

Cada criterio tiene al menos un test.

1. **Contrato del puerto.**
   - **Dado** el adaptador de disco y el proveedor simulado, **cuando** se ejecuta `AttachmentStorageContractTest`, **entonces** ambos cumplen los mismos casos: ida y vuelta de bytes con su SHA-256, clave inexistente, borrado idempotente, claves fuera del espacio permitido y fallo del almacén traducido a `AttachmentStorageUnavailableException`.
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
7. **Almacén caído al descargar.** **Dado** un adjunto en `OBJECT` y el proveedor simulado sin responder a `load`, **cuando** el dueño lo descarga, **entonces** recibe 503 `ATTACHMENT_STORAGE_UNAVAILABLE`, nunca un 500 ni un cuerpo vacío con 200.
8. **Sin regresión.**
   - Siguen en verde los tests de la spec 005 y la 008, `ModularityTests`, `OpenApiContractTest` (con el snapshot regenerado si cambia) y la suite completa (`./mvnw -B verify`).
   - El rollback del alta sigue borrando el fichero del almacén en el que se escribió.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

- **Migración nueva:** `V<yyyyMMddHHmm>__incidents_add_attachment_storage_location.sql`, que añade `storage_location varchar(16) not null default 'LOCAL'` con un `check` de los valores permitidos.
- No se edita ninguna migración integrada.
- `ddl-auto: validate` tiene que seguir arrancando.

## Impacto en otros módulos

- Ninguno en el código.
- Contrato: un código de error nuevo en dos rutas de P2. El frontend ya muestra cualquier `code` desconocido con `messageForError`. Si se quiere un texto propio, va en una issue aparte de frontend.

## Deuda técnica (`docs/specs/incidents/deuda-tecnica.md`)

| ID | Decisión | Criterio de retirada | Se resuelve con |
|---|---|---|---|
| D-24 (nueva) | El almacén `OBJECT` solo existe como doble de pruebas; en la aplicación el activo sigue siendo `LOCAL` | Adaptador real cumpliendo el mismo `AttachmentStorageContractTest` contra un SeaweedFS o S3 en Testcontainers | ADR derivado del DD-005 y su adaptador (#198 o issue siguiente) |
| D-12 | Se actualiza: el código ya permite otro almacén, pero en la aplicación sigue en disco | El mismo que D-24 | El mismo que D-24 |

## Supuestos

- `[CONFIRMADO]` El DD-005 fue validado por el profesor el 1/12. Su ADR aún no existe y el ADR-0010 sigue aceptado.
- `[CONFIRMADO]` Las subidas son peticiones independientes del alta (spec `frontend/006`): repetir una no repite la incidencia.
- `[CONFIRMADO]` La descarga ya responde 404 a un ciudadano ajeno antes de leer el fichero (`AttachmentService.loadContent`).
- `[INFERIDO]` Hoy un fallo de escritura acaba como `UncheckedIOException` y 500 `INTERNAL_ERROR`. Lo confirma el test del paso 1 antes de cambiarlo.

## Preguntas abiertas

1. **Cómo sabe cada adjunto dónde vive.**
   - **A (recomendada):** columna `storage_location` y selección explícita. Es lo que pide el DD-005 §7.3 y permite migrar y volver atrás fila a fila.
   - **B:** sin columna: leer del almacén activo y, si no está, del disco. No cambia el esquema, pero cada lectura de un adjunto antiguo cuesta dos accesos y un fichero perdido se confunde con uno antiguo.
2. **Código del fallo de almacén.**
   - **A (recomendada):** 503 `ATTACHMENT_STORAGE_UNAVAILABLE` en la subida y en la descarga. Es un error reconocible y reintentable que el cliente distingue de un fallo general.
   - **B:** mantener 500 `INTERNAL_ERROR`. No cambia el contrato, pero el cliente no sabe que puede reintentar.
3. **Dónde vive el proveedor simulado.**
   - **A (recomendada):** solo en `src/test`. La aplicación no carga código de pruebas y no se adelanta nada al ADR.
   - **B:** también en `src/main`, tras un perfil `demo`, para enseñarlo sin SeaweedFS. Añade código que no usa la aplicación real.
4. **Enlace con la issue.**
   - **A (recomendada):** `Refs #198`. #198 habla de servir las evidencias desde un almacenamiento externo, y eso necesita el ADR y el adaptador real. La issue sigue abierta.
   - **B:** `Closes #198`, porque sus criterios literales (lectura de anteriores y nuevos, 404 a terceros, reintento sin repetir el alta, contrato en el CI con un proveedor simulado) quedan cubiertos. El adaptador real iría en una issue nueva.
