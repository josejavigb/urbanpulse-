# Plan · incidents/005 · Adjuntos: subida, listado y descarga autorizada

Spec: [spec.md](spec.md) · Issue: **#20** (`Closes #20`) · Rama: `feature/incidents-attachments` (parte de #50 → #49; HEAD `a2d0b25` incluye además el commit de documentación de la alineación con el ADR-0012)

## Contexto

RF05 y RF13 piden que el ciudadano adjunte fotos y vídeos a sus incidencias, guardados fuera de la base de datos (ADR-0010), y que solo quien tiene permiso pueda listarlos y descargarlos. Esta spec añade:
- La entidad `Attachment` y su migración.
- Un puerto de almacenamiento con implementación en disco local.
- La subida (multipart), validando el tamaño y el **tipo real** por los primeros bytes.
- El listado paginado (reutilizando `shared.CursorPage` y `PageCursor`) y la descarga con permisos.
- El borrado del fichero si la transacción se deshace.

No hay dependencias nuevas, y no se tocan ni el ADR-0010 ni `shared`.

## Hechos comprobados

- **La spec está aprobada y no tiene ningún `[PENDIENTE]`,** pero se llama `spec-005.md`. Todas las demás, y `docs/specs/README.md`, usan `spec.md`, así que la renombro en el paso 0 (está sin trackear).
- **Código reutilizable:**
  - `IncidentService.findForCurrentUser(id)`: 404 `INCIDENT_NOT_FOUND`, igual si no existe o es ajena, y deja el log.
  - `shared.CursorPage.of(...)` y `PageCursor`.
  - `identity.CurrentUserService`.
  - El patrón de keyset de `IncidentRepository` (`@Query` + `Limit`).
  - El estilo de las excepciones (`code()` y `@ResponseStatus` provisional).
  - El de las migraciones (constraints con nombre, índice `<tabla>_<cols>_idx`) y el de `DatabaseMigrationTest` (`pg_get_constraintdef` y `pg_get_indexdef`).
- **Estado actual:**
  - No hay nada de multipart, almacenamiento ni `TransactionSynchronization` en ninguna rama ni bloque.
  - `application.yml` no tiene `spring.servlet.multipart` ni `urbanpulse.storage`.
  - `data/` no está en `.gitignore`.
  - `docker-compose.yml` solo tiene PostgreSQL, así que se aplica D-13.
- **APIs (jars de `~/.m2`; Spring 7.0.6, Boot 4.0.5, Tomcat 11.0.20):**
  - **Verificado:**
    - `MaxUploadSizeExceededException` implementa `ErrorResponse` con `CONTENT_TOO_LARGE` (413), y `DefaultHandlerExceptionResolver` la resuelve por la vía genérica de `ErrorResponse`.
    - Los valores por defecto de Boot: `max-file-size` es 1MB, `max-request-size` 10MB y `server.tomcat.max-swallow-size` **2MB**.
    - `ResponseEntity<Resource>` atiende `Range` (206 + `Accept-Ranges`), **salvo con `InputStreamResource`, que queda excluido**.
    - `MockMvcRequestBuilders.multipart` y `MockMultipartFile`.
    - `TransactionSynchronization.afterCompletion` + `STATUS_ROLLED_BACK`, y `TransactionSynchronizationManager.registerSynchronization`.
    - `MessageDigest`, `DigestInputStream` y `HexFormat`.
  - **NO VERIFICADO** (lo prueban los tests o la Fase C):
    - MockMvc **no** aplica el límite de tamaño, así que el 413 se prueba con una petición HTTP real.
    - Que Hibernate `validate` acepte `char(64)` para `sha256` con `@JdbcTypeCode(SqlTypes.CHAR)`.
    - Que `max-swallow-size: 100MB` evite el corte (prueba real).
- **Decidido contigo:**
  1. **`AttachmentStorage.load` devuelve un `Resource`** (en local, un `PathResource`), así que `Range` funciona sin código propio.
  2. **`server.tomcat.max-swallow-size: 100MB`.**

## Pasos

Uno a uno y en orden; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

### 0. Preparación (yo)
- Ejecutar `./mvnw -B verify` como línea base (216 tests esperados).
- Renombrar `005-adjuntos/spec-005.md` → `spec.md`.
- Guardar este plan en `005-adjuntos/plan.md`.
- [x] Hecho (línea base: 216 tests en verde; spec-005.md renombrada a spec.md)

### 1. Detección de tipo (primero el test)
- **Test primero:** `incidents/domain/AttachmentTypeTest` (unitario):
  - `detect_withJpegPngMp4Signatures_returnsType`, parametrizado. La firma de MP4 es `ftyp` en los bytes 4–7.
  - `detect_withOtherOrShortContent_returnsEmpty`: PDF (`%PDF`), texto, menos de 8 bytes y 0 bytes.
  - `fromDeclared_matchesOnlyTheDetectedType`, la regla de coherencia: se ignoran los parámetros (`; charset=…`) y las mayúsculas.
- **Fichero:** `incidents/domain/AttachmentType.java`.
  - Enum `JPEG("image/jpeg","jpg")`, `PNG("image/png","png")`, `MP4("video/mp4","mp4")`.
  - `static Optional<AttachmentType> detect(byte[] header)`, `boolean matchesDeclared(String declaredContentType)`, `contentType()`, `extension()`, y `static final int HEADER_LENGTH = 8`.
- **Verificar:** `./mvnw -Dtest=AttachmentTypeTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 2. Almacenamiento en disco (primero el test)
- **Test primero:** `incidents/storage/LocalFileSystemAttachmentStorageTest` (unitario, con `@TempDir`):
  - `store_thenLoad_returnsSameBytesAndHash`, con el `sha256` de un contenido conocido y `sizeBytes`.
  - `delete_removesFile`.
  - `load_withKeyOutsideRoot_isRejected` (criterio 6: `"../x"` y una ruta absoluta).
  - `constructor_createsMissingRoot`.
  - `store_whenWriteFails_leavesNoPartialFile`.
- **Ficheros** (`incidents/storage/`, interno):
  - `AttachmentStorage.java`: `StoredContent store(String storageKey, InputStream content)`, `Resource load(String storageKey)` y `void delete(String storageKey)`. Javadoc: ADR-0010.
  - `StoredContent.java`: `record(long sizeBytes, String sha256)`. Se calcula al escribir, con `DigestInputStream` + `HexFormat`.
  - `LocalFileSystemAttachmentStorage.java`: `@Component`.
    - Recibe `@Value("${urbanpulse.storage.path}") Path`.
    - Hace `Files.createDirectories` en el constructor.
    - Un método privado `resolve(key)` normaliza la ruta y comprueba `startsWith(root)`; si no, lanza `IllegalArgumentException`.
    - `load` devuelve un `PathResource`.
- **Configuración:**
  - `application.yml`: `urbanpulse.storage.path: ${URBANPULSE_STORAGE_PATH:./data/attachments}`.
  - Nuevo `src/test/resources/application.properties`: `urbanpulse.storage.path=target/test-attachments`. Así ningún test escribe en `./data` (la spec pide un directorio temporal para los tests) y no hace falta un contexto por clase.
- **Verificar:** `./mvnw -Dtest=LocalFileSystemAttachmentStorageTest test` y `./mvnw -Dtest=BackendApplicationTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 3. Migración, entidad y repositorio (primero el test)
- **Tests primero:**
  - `incidents/domain/AttachmentTest`: la fábrica guarda los datos, trunca `createdAt` a micros y no tiene setters.
  - En `DatabaseMigrationTest`:
    - `attachmentsContentTypeCheck_afterMigrations_allowsEveryAttachmentType`.
    - `attachmentsSizeBytesCheck_withZero_rejectsRow`.
    - `attachments_afterMigrations_haveIncidentForeignKeyAndUniqueStorageKey`.
    - `attachmentsIncidentCreatedIndex_afterMigrations_coversListingOrder`.
- **Ficheros:**
  - Nueva migración `V<yyyyMMddHHmm>__incidents_create_attachments.sql`: la tabla de la spec, con `attachments_pkey`, `attachments_incident_id_fkey`, `attachments_storage_key_key` (unique), `attachments_content_type_check`, `attachments_size_bytes_check` y el índice `attachments_incident_created_idx (incident_id, created_at desc, id desc)`.
  - `incidents/domain/Attachment.java`:
    - Fábrica `Attachment.store(incidentId, uploaderId, storageKey, AttachmentType type, StoredContent stored, Instant now)`.
    - `sha256` con `@JdbcTypeCode(SqlTypes.CHAR) @Column(length = 64)`.
  - `incidents/domain/AttachmentRepository.java`: dos métodos de keyset con `Limit`, como en `IncidentRepository`.
- **Verificar:** `./mvnw -Dtest='AttachmentTest,DatabaseMigrationTest,BackendApplicationTest' test` (`validate` arranca).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho (validate acepta sha256 char(64) con @JdbcTypeCode(SqlTypes.CHAR))

### 4. Fachada `AttachmentService` (primero el test)
- **Tests primero:**
  - En `IncidentStatusTest`: `isFinal_onlyForRejectedAndClosed`. Se deriva de `canTransitionTo`: final quiere decir sin salidas.
  - `incidents/AttachmentServiceTest`, con Mockito, `TransactionSynchronizationManager.initSynchronization()` en `@BeforeEach` y `OutputCaptureExtension`:
    - `upload_validJpeg_storesWithUuidKeyAndSavesDetectedType`.
    - `upload_typeNotAllowedOrMismatchOrEmpty_throws422AndStoresNothing`, parametrizado (criterios 3, 4 y 5 para el vacío).
    - `upload_inFinalStatus_throws409AndStoresNothing` (criterio 12).
    - `upload_onOthersOrMissingIncident_propagatesIncidentNotFound` (criterio 7).
    - `upload_whenTransactionRollsBack_deletesStoredFile` (criterio 11: ejecuta las sincronizaciones con `STATUS_ROLLED_BACK`).
    - `findForIncident_returnsPageViaCursor`.
    - `loadContent_ownAttachment_returnsResourceAndMetadata`.
    - `loadContent_othersOrMissing_throwsAttachmentNotFoundAndLogsDenial` (criterio 10).
- **Ficheros (raíz de `incidents`):**
  - `IncidentStatus.java`: añadir `public boolean isFinal()`. No cambia nada de lo que ya hace.
  - `AttachmentResponse.java`, el record exacto de la spec.
  - `AttachmentContent.java`: `record(Resource content, String contentType, long sizeBytes, String filename)`.
  - Tres excepciones, con `code()` y `@ResponseStatus` provisional y el comentario de D-01:
    - `AttachmentNotFoundException` (404, `ATTACHMENT_NOT_FOUND`).
    - `AttachmentTypeNotAllowedException` (422, `ATTACHMENT_TYPE_NOT_ALLOWED`).
    - `IncidentNotAcceptingAttachmentsException` (409, `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`).
  - `AttachmentService.java`:
    - **`upload` (`@Transactional`):**
      1. `incidentService.findForCurrentUser(id)` (404 y log reutilizados).
      2. Si `status.isFinal()`, 409.
      3. Lee los primeros 8 bytes con `PushbackInputStream` y detecta el tipo con `matchesDeclared`; si no hay tipo, 422.
      4. Genera la clave con `UUID`.
      5. Hace `storage.store`.
      6. Registra `afterCompletion(STATUS_ROLLED_BACK)` → `storage.delete(key)`.
      7. Guarda con `save` y devuelve la respuesta.
    - **`findForIncident`:** `findForCurrentUser`, el keyset con `Limit.of(pageSize + 1)` y `CursorPage.of`.
    - **`loadContent`:**
      - Busca el adjunto. Si no existe, 404 `ATTACHMENT_NOT_FOUND`.
      - Comprueba que la incidencia del adjunto es del usuario actual, con `IncidentRepository` (mismo módulo). Si es ajena, deja `log.warn` y lanza el mismo 404.
      - No usa `findForCurrentUser`, porque daría `INCIDENT_NOT_FOUND`.
- **Verificar:** `./mvnw -Dtest='AttachmentServiceTest,IncidentStatusTest' test` y `./mvnw -Dtest=ModularityTests test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 5. Controlador y configuración de multipart
- **Tests:** `incidents/web/AttachmentControllerTest`, con `@WebMvcTest` y `@MockitoBean AttachmentService`:
  - `upload_returns201WithLocationAndBody`, con `Location` terminado en `/api/v1/attachments/{id}/content`.
  - `upload_withoutFile_returns400`.
  - `list_withInvalidParams_returns400WithoutCallingService`.
  - `download_setsContentTypeLengthDispositionAndNosniff` (criterio 9).
  - `download_withRange_returns206` (`Range: bytes=0-3`).
- **Ficheros:**
  - `incidents/web/AttachmentController.java`:
    - `POST /api/v1/incidents/{id}/attachments` (`@RequestParam("file") MultipartFile`).
    - `GET /api/v1/incidents/{id}/attachments` (`pageSize` 1–100 con 20 por defecto, y `pageToken`).
    - `GET /api/v1/attachments/{attachmentId}/content`, que devuelve `ResponseEntity<Resource>` con `contentType`, `contentLength`, `Content-Disposition: inline; filename="attachment-{id}.{ext}"` y `X-Content-Type-Options: nosniff`.
  - `application.yml`:
    - `spring.servlet.multipart.max-file-size: 20MB` y `max-request-size: 21MB`.
    - `server.tomcat.max-swallow-size: 100MB`, con un comentario que explique por qué.
- **Verificar:** `./mvnw -Dtest=AttachmentControllerTest test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 6. Integración de punta a punta
- **Tests:**
  - **`incidents/AttachmentIntegrationTest`**, con `@SpringBootTest`, `@AutoConfigureMockMvc`, Testcontainers y `@MockitoBean CurrentUserService`:
    - Criterios 1 y 2: subir un JPEG, un PNG y un MP4 da 201; el fichero existe en `target/test-attachments/<storageKey>` y el `sha256` coincide.
    - Criterios 3, 4 y 5 (vacío): no queda ni fila ni fichero, comparando el número de filas y el de ficheros del directorio.
    - Criterio 6: con el nombre `../../etc/passwd`, se guarda con una clave UUID dentro del directorio y no aparece nada fuera.
    - Criterio 7: subir o listar en una incidencia ajena o inexistente da el mismo 404.
    - Criterio 8: con 3 adjuntos y `pageSize = 2`, salen 2 y después 1 con token `null`.
    - Criterio 9: descarga con los mismos bytes, las cabeceras y un 206 con `Range`.
    - Criterio 10: un adjunto ajeno o inexistente da el mismo 404 `ATTACHMENT_NOT_FOUND`, y el log lo registra.
    - Criterio 11: un `TransactionTemplate` externo con rollback, y después el fichero ya no existe.
    - Criterio 12: con la incidencia en `REJECTED` y en `CLOSED`, 409.
  - **`incidents/AttachmentUploadLimitIntegrationTest`**, con `webEnvironment = RANDOM_PORT`:
    - Criterio 5: sube 25 MB con `java.net.http.HttpClient`, con un cuerpo multipart montado a mano, porque MockMvc no aplica el límite y no se añaden dependencias.
    - Se espera **413 sin corte de conexión**, y que no quede ni fila ni fichero.
- **Verificar:** `./mvnw -Dtest='AttachmentIntegrationTest,AttachmentUploadLimitIntegrationTest' test`.
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### 7. Deuda, configuración y documentación
- **`deuda-tecnica.md`:**
  - D-11 a D-17, como en la spec, con "Se resuelve con" (D-11 y D-17 → #42; el resto "—").
  - D-01 amplía la lista de excepciones con las tres de adjuntos y añade la spec 005 al origen.
- **`.gitignore`:** `data/`.
- **`CHANGELOG.md` → `[Unreleased]` → `Added`:** la subida, el listado y la descarga de adjuntos (RF05), los formatos, el tamaño y la variable `URBANPULSE_STORAGE_PATH`.
- **`docs/deployment.md`:** una fila `URBANPULSE_STORAGE_PATH` en la tabla de variables, con el valor por defecto `./data/attachments`. No lo pide la tarea, pero es una variable nueva de despliegue (anotado).
- **Lo ejecuta:** subagente general (`sonnet`).
- [x] Hecho

### Fase C
1. `./mvnw -B verify`.
2. **Prueba manual:**
   - `docker compose up -d` y `./mvnw spring-boot:run` en segundo plano.
   - Con `curl`: crear una incidencia, subir un JPEG (201), subir 25 MB (413, sin `curl: (55)`/`(56)`), descargar (bytes iguales) y comprobar con `ls data/attachments` que hay un nombre UUID.
   - Parar la aplicación.
3. `spec-verifier` (`opus`).
4. Corregir y volver a ejecutar `verify`.
5. Spec → `estado: implementada`.
6. Informe.

## Criterio → test

| # | Test(s) |
|---|---|
| 1, 2 | `AttachmentIntegrationTest` (JPEG/PNG/MP4), `AttachmentServiceTest.upload_validJpeg_…`, `AttachmentTypeTest.detect_…`, `LocalFileSystemAttachmentStorageTest.store_thenLoad_…` |
| 3, 4 | `AttachmentTypeTest`, `AttachmentServiceTest.upload_typeNotAllowedOrMismatchOrEmpty_…`, `AttachmentIntegrationTest` |
| 5 | `AttachmentUploadLimitIntegrationTest` (413 real), y el vacío en `AttachmentServiceTest` y `AttachmentIntegrationTest` |
| 6 | `LocalFileSystemAttachmentStorageTest.load_withKeyOutsideRoot_isRejected`, `AttachmentIntegrationTest` (`../../etc/passwd`) |
| 7 | `AttachmentServiceTest.upload_onOthersOrMissingIncident_…`, `AttachmentIntegrationTest` |
| 8 | `AttachmentIntegrationTest`, `AttachmentControllerTest.list_withInvalidParams_…` |
| 9 | `AttachmentControllerTest.download_*` (incluido el 206), `AttachmentIntegrationTest` |
| 10 | `AttachmentServiceTest.loadContent_othersOrMissing_…` (log), `AttachmentIntegrationTest` |
| 11 | `AttachmentServiceTest.upload_whenTransactionRollsBack_…`, `AttachmentIntegrationTest` (rollback real) |
| 12 | `IncidentStatusTest.isFinal_…`, `AttachmentServiceTest.upload_inFinalStatus_…`, `AttachmentIntegrationTest` |
| 13 | `DatabaseMigrationTest.attachments*` |
| 14 | `ModularityTests` |

## ¿Qué haría fallar esto?

- **Tomcat corta la conexión con subidas grandes** en vez de dar 413: lo detectan el test real con puerto aleatorio y el `curl` de la Fase C.
- **`char(64)` no pasa `validate`:** falla `BackendApplicationTest`. En ese caso paro y pregunto antes de cambiar el tipo de la columna (es la spec).
- **Fichero huérfano tras un rollback:** lo detecta el criterio 11 con la transacción real.
- **Se lee el tipo de la cabecera y no de los bytes:** lo detecta el criterio 4 (texto con `image/jpeg`).
- **Path traversal:** lo detecta el criterio 6 (clave fuera del directorio y nombre malicioso).
- **La descarga ajena distingue entre "ajeno" e "inexistente":** lo detecta el criterio 10 (excepción, código y mensaje iguales).
- **`Range` no funciona** porque alguien devuelve un `InputStreamResource`: lo detecta `download_withRange_returns206`.
- **Los tests escriben en `./data`:** lo evita `src/test/resources/application.properties`.

## Decisiones menores (irán al informe)

1. **El estado final se calcula con `IncidentStatus.isFinal()`**, a partir de la tabla de transiciones, en vez de una lista aparte.
2. **Subir y listar reutilizan `findForCurrentUser`.** La descarga comprueba la propiedad por su cuenta, para dar `ATTACHMENT_NOT_FOUND`.
3. **`store` devuelve `StoredContent(sizeBytes, sha256)`**, calculado mientras se escribe el fichero.
4. **El tipo se detecta con `PushbackInputStream`** (8 bytes), sin leer el fichero entero en memoria. Un fichero vacío da 422 `ATTACHMENT_TYPE_NOT_ALLOWED`.
5. **Los tests guardan en `target/test-attachments`** mediante `src/test/resources/application.properties`.
6. **El 413 se prueba con `java.net.http.HttpClient`**, sin `TestRestTemplate`, porque no se añaden dependencias.
7. **Se añade una fila en `docs/deployment.md`** para la variable nueva.
8. **La spec pasa a llamarse `spec.md`**, como las demás.

## Pendiente para otros PR (no se toca)

- El ADR-0010 dice "montada como volumen en docker-compose", y hoy no es así: es la deuda D-13. El ADR no se modifica.
- La skill `frontend-feature` dice `accept="image/*,video/mp4"`, y la spec 005 fija `image/jpeg,image/png,video/mp4`. Se ajustará con la primera spec del frontend.

## Preguntas abiertas

Ninguna: las dos dudas serias (`Range` y `max-swallow-size`) están resueltas contigo.
