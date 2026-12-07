# Plan · 016 · Subida fiable de adjuntos

Spec: [spec.md](spec.md) · Issues #199 y #200 (`Closes #199`, `Closes #200`).

El plan no cambia el alcance de la spec. Los comandos son para Windows y se lanzan desde la raíz del repositorio. Nacho (@IgnacioUMA) revisa la PR como dueño del ADR-0026. El detalle de la incidencia no cambia, así que no hace falta pedir revisión a Juanjo.

## Punto de partida

- **`AttachmentService.upload(Long, String, InputStream)`** es `@Transactional`. Escribe en `storages.active()`, registra un `TransactionSynchronization` que borra el fichero si hay rollback y guarda la fila con `Attachment.store(...)`. Lo usan `AttachmentStorageLocationIntegrationTest` (con una `TransactionTemplate` externa) y `AttachmentServiceTest` (`serviceWithActive`, con 4 argumentos).
- **`AttachmentControllerTest`** es un `@WebMvcTest` que solo simula `AttachmentService`. Por eso el controlador sigue con un único colaborador.
- **Fallo del disco.** `LocalFileSystemAttachmentStorage.store` usa `Files.copy` sin `REPLACE_EXISTING`, pero su `catch (IOException)` llama a `deleteQuietly(target)` también ante `FileAlreadyExistsException`: borra el fichero que ya existía. Con la creación condicional es un fallo real. Se arregla con un test de regresión que primero está en rojo.
- **El doble** `InMemoryObjectAttachmentStorage` ya hace `putIfAbsent` y lanza `IllegalStateException`. Lo comprueba `store_existingKey_doesNotOverwrite`, de la 013.
- **Tabla `attachments`:** el `check` de `content_type` admite `image/jpeg`, `image/png` y `video/mp4`. `storage_key` es única. `insertLegacyLocalAttachment`, de la 013, inserta filas sin las columnas nuevas, así que estas tienen que tener valor por defecto o admitir nulo.
- **`AttachmentType`** excluye a propósito la marca `qt  `. `AttachmentTypeTest` la incluye en `unknownContents()`. Los tests de la 005 envían un MOV declarado como `video/mp4` y esperan 422, que se mantiene porque el tipo detectado no coincide con el declarado.
- **JPEG y PNG falsos.** Los tests de la 005 y la 013 usan la firma seguida de texto, y comparan los bytes y el SHA-256 al descargar. El saneado no puede tocar lo que no sabe analizar.
- **Reloj y tareas.** El patrón es `@Bean(name = "…Clock", defaultCandidate = false)`, como en `lifecycle`. En los tests las tareas se apagan con `cron=-` en `src/test/resources/application.properties`.
- **Bloqueos.** Hibernate 7.2.7 no aplica el tiempo de espera del bloqueo en PostgreSQL (`IncidentService.lockForUpdate`), así que los bloqueos nuevos van en SQL nativo (`FOR UPDATE NOWAIT` y `FOR UPDATE SKIP LOCKED`).
- **Frontend.** Usa `components['schemas']['AttachmentResponse']` y sube sin cabecera. El esquema del 201 no puede cambiar.
- **Migraciones.** La última integrada es `V202612051810`. La PR de la 014 reserva `V202612051820`. La nuestra es `V202612061600`.

## Decisiones técnicas

| # | Decisión | Por qué |
|---|---|---|
| T1 | `storage.AttachmentStorageOutcomeUnknownException extends AttachmentStorageUnavailableException`. El adaptador la lanza si agota el tiempo, recibe un 5xx o se corta la conexión después de empezar a enviar. Un fallo antes de enviar sigue siendo `AttachmentStorageUnavailableException`. | Sin cabecera, un resultado incierto sigue siendo 503 sin fila, como en la 013. Con cabecera, el servicio captura primero la subclase. El disco nunca lanza esta excepción. |
| T2 | `store` pasa a ser "crear si no existe" por contrato. Si la clave ya existe, lanza `storage.AttachmentObjectAlreadyExistsException extends IllegalStateException` sin tocar el objeto. En el disco se escribe un temporal `.<clave>.<uuid>.part` con `CREATE_NEW` y después se hace `Files.move` sin `REPLACE_EXISTING`. | Es la menor superficie posible. El test de la 013 sobre el doble sigue en verde sin tocarlo. El objeto solo se ve cuando está completo. |
| T3 | `Optional<StoredContent> inspect(String key)`: vacío si no existe, y longitud y SHA-256 si existe. | Reutiliza `StoredContent`. Un S3 real tendrá que dar el SHA-256, porque el ETag no basta (DD-005 §7.4). |
| T4 | `Stream<String> keysOlderThan(Instant cutoff)` y `AttachmentStorageSelector.all()`. | Es lo mínimo que también permite S3 (`ListObjectsV2` con `LastModified`). |
| T5 | `IDEMPOTENCY_KEY_IN_PROGRESS` se responde en tres casos: (a) la reserva tiene un `select … for update nowait` en curso; (b) el insert choca con la única parcial (`DataIntegrityViolationException`); (c) la fila está `PENDING` y `attempted_at` cae dentro de `upload-in-progress-timeout` (2 min, el plazo de la petición del DD-005). | Sin advisory lock, que retendría la transacción y la conexión durante los 60 s de escritura. Sin un `Set` en memoria, porque puede haber varias instancias. |
| T6 | `AttachmentService` sigue siendo la única fachada. La sobrecarga con clave no es transaccional. Reservar, publicar y marcar fallo están en `AttachmentReservations`, un `@Component` de paquete con `TransactionTemplate` en `PROPAGATION_REQUIRES_NEW`. | Un `@Transactional` llamado desde el mismo bean no pasa por el proxy. La reserva queda confirmada antes de escribir y no se retiene ninguna conexión durante la escritura. |
| T7 | No se guarda la respuesta HTTP: `AttachmentUploadResponse` se reconstruye desde la fila. La clave no caduca. `GET attachment-uploads` solo lee. | Aclaración 2 de la spec. El ADR-0028 lo fija como el plazo que el 0026 deja a la primera spec; la respuesta reconstruida sí es desviación. |
| T8 | `incidents/config/IncidentsConfiguration` declara `@Bean(name = "incidentsClock", defaultCandidate = false)` y `@EnableScheduling`. Se inyecta con `@Qualifier`. | Sigue el patrón de `lifecycle` sin un segundo `Clock` candidato, que rompería Modulith. |
| T9 | `domain/PhotoMetadataStripper` (`public final`, `static byte[] strip(AttachmentType, byte[])`). Si no puede analizar la estructura, devuelve los bytes tal cual. Se aplica en los dos caminos. | Es lógica pura que se prueba sin Spring, y protege los ficheros falsos de la 005 y la 013. |
| T10 | `AttachmentQuota` es un `@Component` de paquete con `require(incidentId, uploaderId, sizeBytes)`. La usan el camino sin clave (antes de `store`) y `AttachmentReservations` (al crear la reserva y al reabrir una `FAILED`). | Un reintento sobre una fila `AVAILABLE` no puede dar 422, así que con clave la cuota se comprueba dentro de la reserva. |
| T11 | `AttachmentReconciliationTask` hace tres fases idempotentes: (1) `PENDING` y `FAILED` con `expires_at < now` pasan a `EXPIRED`, que es terminal; (2) cada `PENDING` con `attempted_at < now - reconcile-after`, en su propia transacción y con `SKIP LOCKED`, se resuelve con `inspect`: si coincide pasa a `AVAILABLE`, si no existe a `FAILED`, y si los bytes son otros a `FAILED` con `log.error`; (3) se borran los objetos más antiguos que la gracia cuya clave no tiene fila viva (`status <> 'EXPIRED'`). | Las cargas activas quedan fuera por construcción, porque la fila se crea antes que el objeto. |
| T12 | En la raíz de `incidents`, públicos: `AttachmentStatus`, `AttachmentUploadResponse` y las excepciones del contrato. De paquete: `AttachmentReservations`, `AttachmentQuota`, `AttachmentReconciliationTask` y `PreparedUpload`. En `domain`: `PhotoMetadataStripper`. En `storage`: las dos excepciones nuevas. | Solo se publica lo que sale en el contrato. |
| T13 | Configuración en `urbanpulse.incidents.attachments.*`: `max-per-incident: 10`, `max-bytes-per-user-per-day: 200MB`, `upload-in-progress-timeout: 2m`, `reservation-ttl: 24h`, `reconcile-after: 15m`, `orphan-grace: 24h` y `reconcile-cron: 0 */10 * * * *`. Al arrancar se valida `reconcile-after > upload-in-progress-timeout`. | Así la conciliación no marca `FAILED` una escritura que sigue en curso. |

## Pasos

### 1. ADR-0028

- **Ficheros:**
  - `docs/architecture/adrs/0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md` (nuevo, `proposed`, con `template.md` y la skill `adr`).
  - Una fila nueva en `docs/architecture/adrs/README.md`.
  - El 0010 y el 0026 no se reescriben. `workspace.dsl` no cambia, porque no hay contenedores ni relaciones nuevas.
- **Contenido:**
  - **Contexto:** DD-005 §7.2-7.6, #199 y #200.
  - **Opciones:** subida a través del backend con reserva; URL prefirmadas, que se descartan (no se puede quitar el EXIF y habría que repartir credenciales); reintento a ciegas, que duplica.
  - **Reglas:** estados, única parcial, un solo intento de escritura, creación condicional, cuotas, saneado y plazos.
  - **Lo que fija del 0026:** la clave en la fila, sin caducidad (el 0026 deja el plazo a la primera spec).
  - **Desviaciones del 0026:** cabecera opcional (D-31) y respuesta reconstruida desde la fila.
  - **Formatos:** "Modifica la lista de formatos del 0010: añade `video/quicktime` con `ftyp qt  `".
- **Test que lo demuestra:** documento; se comprueba que los enlaces resuelven.
- **Verificar:** `git diff --stat docs/architecture`
- [x] Hecho

### 2. Migración, estados y solo `AVAILABLE` en el listado y la descarga

- **Ficheros:**
  - `V202612061600__incidents_add_attachment_upload_reservation.sql`:
    - columnas `status varchar(16) not null default 'AVAILABLE'`, `idempotency_key uuid`, `received_sha256 char(64)`, `attempted_at` y `expires_at` (`timestamp(6) with time zone`);
    - `check` de los cuatro estados;
    - `check` de que, si hay `idempotency_key`, también hay `received_sha256`, `attempted_at` y `expires_at`;
    - `content_type` admite `video/quicktime`;
    - índice único parcial `(uploader_id, incident_id, idempotency_key) where idempotency_key is not null`;
    - índice `(attempted_at) where status = 'PENDING'`;
    - índice `(uploader_id, created_at)`.
  - `incidents/AttachmentStatus.java`.
  - `domain/Attachment.java`: campos nuevos; `store(...)` deja la fila `AVAILABLE` y mantiene su firma; nuevos `reserve(...)`, `publish(now)` (solo desde `PENDING` antes de `expiresAt`), `fail()`, `retry(now)` (conserva `storageKey`), `expire()` e `isAttemptInProgress(now, lease)`.
  - `domain/AttachmentRepository.java`: el listado pasa a `@Query` con `status = AVAILABLE` y conserva el nombre de sus métodos.
  - `AttachmentService.loadContent`: si la fila no es `AVAILABLE`, `AttachmentNotFoundException` antes de tocar el almacén.
- **Test que lo demuestra:**
  - `DatabaseMigrationTest`:
    - `migrate_withAttachmentsBeforeReservation_marksThemAvailableAndKeepsData` (criterio 10);
    - `attachmentsStatusCheck_afterMigrations_allowsEveryAttachmentStatus` (criterio 10);
    - `attachments_afterMigrations_haveUniqueIdempotencyKeyPerUploaderAndIncident` (criterio 3);
    - `content_type` con `video/quicktime` (criterio 9).
  - `AttachmentTest`: `store_marksAvailableWithoutReservation` (10), `reserve_createsPendingWithStableStorageKeyAndExpiry` (4), `publish_fromPendingBeforeExpiry_marksAvailable` (6), `publish_fromExpiredOrAvailable_isRejected` (5) y `retry_fromFailed_keepsStorageKey` (4).
  - `AttachmentUploadIntegrationTest.listAndDownload_skipPendingFailedAndExpiredRows` (criterio 10). Clase nueva: activo `OBJECT`, el doble como bean, `urbanpulse.storage.path` aislado y la cuota diaria pequeña.
- **Verificar:** `.\mvnw.cmd -B '-Dtest=DatabaseMigrationTest,AttachmentTest,AttachmentServiceTest,AttachmentIntegrationTest,AttachmentUploadIntegrationTest' test`
- [x] Hecho

### 3. Puerto: creación condicional, comprobación y listado

- **Ficheros:**
  - `storage/AttachmentStorage.java`: contrato de `store` (T1 y T2), `inspect` (T3) y `keysOlderThan` (T4).
  - `storage/AttachmentObjectAlreadyExistsException.java` y `storage/AttachmentStorageOutcomeUnknownException.java` (nuevos).
  - `storage/LocalFileSystemAttachmentStorage.java`: escritura con temporal y `move`, sin borrar el destino si ya existe; `inspect`; `keysOlderThan`.
  - `storage/AttachmentStorageSelector.java`: `all()`.
  - Doble `InMemoryObjectAttachmentStorage`, en tests:
    - `AttachmentObjectAlreadyExistsException`;
    - el instante de cada objeto;
    - `inspect`, `keysOlderThan` y `Operation.INSPECT`;
    - `timeOutOnStore(StoreTimeout.BEFORE_WRITING | AFTER_WRITING)`, que deja de actuar con `recover()`.
- **Test que lo demuestra:**
  - Primero en rojo: `LocalFileSystemAttachmentStorageTest.store_existingKey_keepsExistingFile`, con `@Tag("regression")` (criterio 5).
  - `AttachmentStorageContractTest`:
    - `store_existingKey_keepsObjectAndThrowsAlreadyExists` (5);
    - `inspect_storedObject_returnsSizeAndSha256` (6);
    - `inspect_unknownKey_returnsEmpty` (4 y 6);
    - `inspect_whenStorageFails_throwsAttachmentStorageUnavailable`;
    - `inspect_keyOutsideKeySpace_isRejected`;
    - `keysOlderThan_returnsOnlyObjectsStoredBeforeCutoff` (6).
  - `InMemoryObjectAttachmentStorageContractTest`:
    - `timeOutOnStoreAfterWriting_keepsObjectAndThrowsOutcomeUnknown` (1);
    - `timeOutOnStoreBeforeWriting_storesNothingAndThrowsOutcomeUnknown` (4);
    - `outcomeUnknown_isAttachmentStorageUnavailable`.

    `makeStorageUnavailable()` añade `INSPECT`; es un cambio declarado que no debilita nada.
  - `LocalFileSystemAttachmentStorageTest.store_successOrFailure_leavesNoTemporaryFile` y `keysOlderThan_ignoresTemporaryFiles`.
  - `AttachmentStorageSelectorTest.all_returnsEveryAdapter`.
- **Verificar:** `.\mvnw.cmd -B '-Dtest=LocalFileSystemAttachmentStorageContractTest,InMemoryObjectAttachmentStorageContractTest,LocalFileSystemAttachmentStorageTest,AttachmentStorageSelectorTest,AttachmentStorageLocationIntegrationTest,AttachmentIntegrationTest' test`
- [x] Hecho

### 4. Reserva e `Idempotency-Key` en el servicio

- **Ficheros:**
  - `config/IncidentsConfiguration.java` con `incidentsClock` (T8).
  - `PreparedUpload.java` (record de paquete).
  - `AttachmentReservations.java` (T5 y T6), con estos métodos:
    - `reserve(...)` bloquea la fila con `NOWAIT` y decide:
      - huella distinta → `REUSED`;
      - `EXPIRED` → `ATTACHMENT_UPLOAD_EXPIRED`;
      - `AVAILABLE` → la devuelve;
      - `PENDING` con el intento en curso → `IN_PROGRESS`;
      - `PENDING` vencida o `FAILED` → `retry(now)`;
      - sin fila → `saveAndFlush(reserve(...))`, y si choca con la única parcial → `IN_PROGRESS`.
    - `publish(id)` publica solo desde una reserva vigente.
    - `fail(id)`.
  - `IdempotencyKeyReusedException` (409), `IdempotencyKeyInProgressException` (409) y `AttachmentUploadExpiredException` (409).
  - `AttachmentUploadResponse(UUID idempotencyKey, AttachmentStatus status, AttachmentResponse attachment, String code)`.
  - `domain/AttachmentRepository.java`: `lockReservationNowait` (nativa, `for update nowait`), `lockById` (`for update`) y `findByUploaderIdAndIncidentIdAndIdempotencyKey`.
  - `AttachmentService.java`:
    - El constructor recibe además `AttachmentReservations` y `@Qualifier("incidentsClock") Clock`.
    - `prepare(...)` es privado y común a los dos caminos: acceso, estado final, tipo, `readAllBytes` y huellas.
    - El camino sin clave escribe los bytes preparados y por lo demás no cambia.
    - Nueva sobrecarga `upload(Long, String, InputStream, UUID)`, sin `@Transactional`: reserva; si ya está `AVAILABLE`, responde sin escribir; elige el almacén de la reserva; si la reserva ya existía, primero `inspect`; después `store`. Según el resultado:
      - bien → `publish`;
      - `AlreadyExists` → `inspect`, y después `publish` o `fail` con `log.error`;
      - `OutcomeUnknown` → se queda `PENDING`;
      - `Unavailable` → `fail` y 503.
  - `application.yml`: `upload-in-progress-timeout` y `reservation-ttl`.
  - Cambio mecánico declarado: `AttachmentServiceTest.serviceWithActive` pasa los argumentos nuevos, sin cambiar ninguna aserción.
- **Test que lo demuestra:**
  - `AttachmentServiceIdempotentUploadTest` (unitaria):
    - `upload_withKey_whenStoreSucceeds_publishesAndReturnsAvailable` (3);
    - `upload_withKey_whenStoreOutcomeUnknown_keepsPendingWithoutFailing` (1);
    - `upload_withKey_whenStoreUnavailable_marksFailedAndThrows503` (4);
    - `upload_withKey_whenObjectExistsWithSameHash_publishesWithoutRewriting` (3);
    - `upload_withKey_whenObjectExistsWithOtherHash_failsAndNeverPublishes` (5);
    - `upload_withKey_existingReservation_inspectsBeforeWriting` (4);
    - `upload_withKey_availableReservation_doesNotTouchStorage` (3).
  - `AttachmentReservationsTest`: `reserve_whenInsertHitsUniqueIndex_throwsInProgress` y `reserve_whenRowLockedNowait_throwsInProgress` (3).
  - `AttachmentUploadIntegrationTest`:
    - `upload_sameKeyOtherBytes_throwsReusedWithoutWriting` (3);
    - `upload_sameKeyWhileRowLockedByAnotherTransaction_throwsInProgress` (3, con un latch y sin `sleep`);
    - `upload_sameKeyWithinAttemptLease_throwsInProgress` (3);
    - `upload_expiredKey_throwsUploadExpired` (C2).
- **Verificar:** `.\mvnw.cmd -B '-Dtest=AttachmentServiceTest,AttachmentServiceIdempotentUploadTest,AttachmentReservationsTest,AttachmentUploadIntegrationTest,AttachmentStorageLocationIntegrationTest,AttachmentIntegrationTest,ModularityTests' test`
- [x] Hecho

### 5. Contrato HTTP: 202 y consulta de la operación

- **Ficheros:**
  - `web/AttachmentController.java`:
    - `upload(..., @RequestHeader(name = "Idempotency-Key", required = false) UUID)`:
      - sin clave, igual que hoy;
      - con clave y `AVAILABLE`, 201 con `AttachmentResponse` y `Location` al contenido;
      - con clave y `PENDING`, 202 con `AttachmentUploadResponse` y `Location` a la operación (C5).
    - Una clave que no es UUID da 400 `MALFORMED_REQUEST`.
    - `@ApiResponse` explícitos: 201 (esquema `AttachmentResponse`), 202, 409 y 503.
    - Nuevo `GET /incidents/{id}/attachment-uploads/{idempotencyKey}`.
  - `AttachmentService.findUpload(incidentId, key)` (solo lectura): 401 sin sesión; si la fila no es del usuario y la incidencia, `AttachmentUploadNotFoundException`. Un `FAILED` lleva `code: ATTACHMENT_UPLOAD_FAILED` (C3).
  - `AttachmentUploadNotFoundException` (404).
  - `docs/api/openapi.json` regenerado.
- **Test que lo demuestra:**
  - `AttachmentControllerTest`, donde solo se añaden métodos:
    - `upload_withKeyConfirmed_returns201AttachmentResponse`;
    - `upload_withKeyUncertain_returns202WithLocationToOperation` (1);
    - `upload_withNonUuidKey_returns400MalformedRequest`;
    - `upload_withReusedKey_returns409IdempotencyKeyReused` (3);
    - `upload_withKeyInProgress_returns409IdempotencyKeyInProgress` (3);
    - `getUpload_pendingAvailableOrFailed_returns200WithStatus` (2);
    - `getUpload_unknown_returns404AttachmentUploadNotFound` (2);
    - `getUpload_withoutSession_returns401`.
  - `AttachmentUploadIntegrationTest`, por HTTP:
    - `upload_secondPhotoTimesOutAfterStoring_returns202PendingAndKeepsIncidentAndFirstPhoto` (1);
    - `upload_sameKeySameBytes_returns201SameAttachmentWithoutWriting` (3);
    - `upload_sameKeyOtherBytes_returns409ReusedWithoutWriting` (3);
    - `upload_sameKeyWhileInProgress_returns409InProgress` (3);
    - `upload_sameKeyOtherUser_isAnIndependentUpload`;
    - `getUpload_asOtherCitizenOrUnknownKey_returns404AttachmentUploadNotFound` (2).
  - `OpenApiContractTest` en verde tras regenerar el snapshot.
- **Verificar:**
  - `.\mvnw.cmd -B '-Dtest=AttachmentControllerTest,AttachmentUploadIntegrationTest' test`
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
  - `git diff docs/api/openapi.json`: el 201 no cambia y no aparece un 200.
- [x] Hecho

### 6. Saneado de EXIF

- **Ficheros:**
  - `domain/PhotoMetadataStripper.java` (T9):
    - JPEG: recorre los segmentos desde SOI hasta SOS y quita los APP1 Exif y XMP. Si la orientación no es 1, genera un APP1 mínimo con solo la etiqueta Orientation (C4).
    - PNG: recorre los chunks hasta IEND y quita `eXIf`, `tEXt`, `iTXt` y `zTXt`.
    - Vídeo: lo devuelve igual.
  - `AttachmentService.prepare`: llama a `strip` antes de calcular `sha256`.
  - Ayudante de test `PhotoFixtures`: crea imágenes de 8×8 con ImageIO, con un APP1 Exif con IFD de GPS y XMP, o con `eXIf` y `tEXt` en PNG.
- **Test que lo demuestra (criterio 7):**
  - `PhotoMetadataStripperTest`:
    - `strip_jpegWithExifGpsAndXmp_removesThemAndKeepsPixels`;
    - `strip_jpegWithOrientation_keepsOnlyOrientation` (C4);
    - `strip_pngWithExifAndTextChunks_removesThemAndKeepsPixels`;
    - `strip_imageWithoutMetadata_returnsSameBytes`;
    - `strip_truncatedOrMalformedImage_returnsSameBytes`;
    - `strip_video_returnsSameBytes`;
    - `strip_sameInput_isDeterministic`.
  - `AttachmentUploadIntegrationTest.upload_jpegAndPngWithGps_storeAndDownloadWithoutMetadata`, con y sin clave: la descarga sin `Exif` ni GPS, los píxeles iguales y `sha256` igual a lo descargado.
- **Verificar:** `.\mvnw.cmd -B '-Dtest=PhotoMetadataStripperTest,AttachmentUploadIntegrationTest,AttachmentIntegrationTest,AttachmentStorageLocationIntegrationTest,AttachmentServiceTest' test`
- [x] Hecho

### 7. Cuotas y MOV

- **Ficheros:**
  - `AttachmentQuota.java` (T10) y `AttachmentQuotaExceededException` (422 `ATTACHMENT_QUOTA_EXCEEDED`).
  - `domain/AttachmentRepository.java`: cuenta por incidencia y suma de bytes por usuario desde un instante, en `AVAILABLE` y `PENDING`.
  - `AttachmentService`: el camino sin clave llama a `quota.require` después del tipo y antes de `store`.
  - `AttachmentReservations`: comprueba la cuota al crear una reserva y al reabrir una `FAILED`.
  - `domain/AttachmentType.java`: `MOV("video/quicktime", "mov")` con `ftyp` y la marca `qt  `.
  - `application.yml` con las claves de T13; `@ApiResponse` 422 y regenerar `openapi.json`.
  - Fichero real `src/test/resources/incidents/attachments/sample.mov`, de menos de 5 KB, sin audio ni datos personales.
  - Cambio mecánico declarado: `serviceWithActive` recibe un `mock(AttachmentQuota)`.
  - Cambio de requisito declarado (decisión 4 y ADR-0028): `qt  ` sale de `unknownContents()` y de `detect_withIsoBmffOfAnotherFormat_returnsEmpty` en `AttachmentTypeTest`.
- **Test que lo demuestra:**
  - `AttachmentQuotaTest` (8): `require_belowLimits_passes`, `require_atMaxPerIncident_throws422`, `require_overDailyBytes_throws422` y `require_countsOnlyAvailableAndPending`.
  - `AttachmentUploadIntegrationTest` (8): `upload_overMaxPerIncident_returns422BeforeContactingStorage` (con y sin clave), `upload_overDailyBytes_returns422BeforeContactingStorage` y `upload_failedAndExpiredRows_doNotCountTowardsQuota`.
  - `AttachmentTypeTest` (9): `detect_withQuickTimeBrand_returnsMov` y `matchesDeclared_mov_onlyMatchesVideoQuicktime`.
  - `AttachmentUploadIntegrationTest.upload_realSmallMov_returns201AndDownloadsSameBytes` (9).
  - El 422 de un tipo no admitido lo sigue cubriendo `AttachmentIntegrationTest`, sin cambios.
- **Verificar:**
  - `.\mvnw.cmd -B '-Dtest=AttachmentQuotaTest,AttachmentTypeTest,AttachmentServiceTest,AttachmentIntegrationTest,AttachmentUploadIntegrationTest,DatabaseMigrationTest' test`
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
- [x] Hecho

### 8. Conciliación

- **Ficheros:**
  - `AttachmentReconciliationTask.java` (T11):
    - `@Scheduled(cron = "${urbanpulse.incidents.attachments.reconcile-cron}") reconcile()` devuelve los recuentos de la pasada.
    - Cada fila se trata en su propia transacción.
    - Los logs llevan el id del adjunto y el de la incidencia, nunca el contenido, el EXIF ni la `storage_key`.
    - El constructor valida los plazos.
  - `domain/AttachmentRepository.java` (consultas nativas): `expireReservations(now)`, `findStalePendingIds(cutoff, limit)`, `lockStalePending(id, cutoff)` (`for update skip locked`) y `findLiveStorageKeys(keys)`, por lotes.
  - `config/IncidentsConfiguration.java`: `@EnableScheduling`.
  - `application.yml`: `reconcile-cron`, `reconcile-after` y `orphan-grace`.
  - `src/test/resources/application.properties`: `urbanpulse.incidents.attachments.reconcile-cron=-`.
- **Test que lo demuestra:**
  - `AttachmentReconciliationIntegrationTest`:
    - `reconcile_pendingWithMatchingObject_marksAvailable` (6);
    - `reconcile_pendingWithoutObject_marksFailed` (6);
    - `reconcile_pendingOrFailedPastExpiry_marksExpired` (6);
    - `reconcile_pendingWithOtherBytes_blocksAndLogsWithoutContent` (6);
    - `reconcile_orphanOlderThanGrace_isDeleted` (6);
    - `reconcile_orphanWithinGrace_isKept` (6);
    - `reconcile_activeReservationsAndReferencedObjects_areNotTouched` (6);
    - `reconcile_runTwice_leavesSameState` (6);
    - `reconcile_rowLockedElsewhere_isSkipped` (6);
    - `getUpload_afterReconciliation_returnsAvailableToAuthorAnd404ToOtherCitizen` (2);
    - `lateWrite_afterExpiry_isNeverPublishedAndIsSweptAfterGrace` (5);
    - `lateWrite_onAvailable_doesNotReplaceObject` (5).
  - `AttachmentReconciliationTaskTest.constructor_withReconcileAfterNotAboveLease_fails`.
- **Verificar:** `.\mvnw.cmd -B '-Dtest=AttachmentReconciliationIntegrationTest,AttachmentReconciliationTaskTest,ModularityTests' test`
- [x] Hecho

### 9. Pruebas de fallo (#200) y `verificacion.md`

- **Ficheros:**
  - `AttachmentUploadIntegrationTest`, sección de #200:
    - `failure_connectionRefusedBeforeWriting_returns503FailedAndRetryStoresOnceUnderReservedKey` (4);
    - `failure_timeoutAfterWriting_returns202AndReconciliationPublishes` (1 y 2);
    - `failure_timeoutBeforeWriting_returns202AndRetryAfterLeaseStoresOnce` (4);
    - `failure_afterRecover_retrySameKeyReturnsSameAttachment` (3).

    Cada uno comprueba los residuos: filas por estado, `objectCount()` y `calls(STORE)`.
  - `docs/specs/incidents/016-subida-fiable-de-adjuntos/verificacion.md`, con:
    - una matriz por escenario: cómo se provoca, test, respuesta, estado de la fila, objetos y residuos antes y después de conciliar;
    - la salida de Surefire;
    - un ejemplo de log sin datos sensibles;
    - lo que queda fuera (D-24).
- **Verificar:** `.\mvnw.cmd -B '-Dtest=AttachmentUploadIntegrationTest,AttachmentReconciliationIntegrationTest' test`
- [x] Hecho

### 10. Contrato OpenAPI, deuda y CHANGELOG

- **Ficheros:**
  - `docs/api/openapi.json`: comprobación final.
  - `docs/specs/incidents/deuda-tecnica.md`:
    - D-14 resuelta (conciliación y barrido);
    - D-15 resuelta (la cuota puede pasarse con subidas simultáneas; se anota);
    - D-16 actualizada (se admite MOV; sigue el caso de MP4 o MOV solo de audio);
    - D-17 resuelta para JPEG y PNG;
    - D-24 actualizada;
    - nuevas, con los siguientes ID libres: metadatos de vídeo (GPS en `udta` y `mdta`) y antivirus o cuarentena.
  - `CHANGELOG.md`, en `[Unreleased]`: Added (`Idempotency-Key`, 202 y consulta de la operación, cuotas, MOV y conciliación), Security (sin EXIF ni GPS) y Fixed (el disco ya no borra un objeto que ya existía).
  - `spec.md`: `estado: implementada`.
  - `docs/deployment.md`, si lista las propiedades `urbanpulse.*`.
- **Verificar:** `.\mvnw.cmd -B -Dtest=OpenApiContractTest test`
- [x] Hecho

### 11. Verificación final

- **Comandos:**
  - `.\mvnw.cmd -B verify`.
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test`, y otra vez la suite.
  - `cd frontend; npm ci; npm run lint; npm run build; npm test`.
  - Subagente `spec-verifier` con la ruta de la spec; después, `/code-review` sobre el diff.
- [x] Hecho

## Cambios en otros bloques

- **Código:** ninguno fuera de `incidents`.
- **`application.yml`:** solo se añade `urbanpulse.incidents.attachments.*`.
- **Contrato:** se regenera `docs/api/openapi.json`.
- **Revisiones:** Nacho, por el ADR-0026 (las desviaciones van en el ADR-0028). Juanjo no: el detalle no cambia.
- **Frontend:** no se toca. La subida sin cabecera funciona igual.

## Trazabilidad de criterios

| Criterio | Pasos | Tests |
|---|---|---|
| 1. Alta y primera foto | 3, 5, 9 | `…ContractTest.timeOutOnStoreAfterWriting_…`; `AttachmentServiceIdempotentUploadTest.upload_withKey_whenStoreOutcomeUnknown_…`; `AttachmentUploadIntegrationTest.upload_secondPhotoTimesOutAfterStoring_…`, `failure_timeoutAfterWriting_…` |
| 2. Consulta sin reenviar | 5, 8 | `AttachmentControllerTest.getUpload_*`; `AttachmentReconciliationIntegrationTest.getUpload_afterReconciliation_…`; `AttachmentUploadIntegrationTest.getUpload_asOtherCitizenOrUnknownKey_…` |
| 3. Reintento sin duplicar e `IN_PROGRESS` | 2, 4, 5, 9 | `DatabaseMigrationTest.attachments_afterMigrations_haveUniqueIdempotencyKey…`; `AttachmentReservationsTest.*`; `AttachmentUploadIntegrationTest.upload_sameKey*`, `failure_afterRecover_…`; `PhotoMetadataStripperTest.strip_sameInput_isDeterministic` |
| 4. Envío interrumpido | 2, 3, 4, 9 | `AttachmentTest.retry_fromFailed_keepsStorageKey`; `…ContractTest.inspect_unknownKey_returnsEmpty`; `AttachmentServiceIdempotentUploadTest.upload_withKey_whenStoreUnavailable_…`; `AttachmentUploadIntegrationTest.failure_connectionRefused…`, `failure_timeoutBeforeWriting_…` |
| 5. Escritura tardía | 2, 3, 8 | `AttachmentTest.publish_fromExpiredOrAvailable_isRejected`; `AttachmentStorageContractTest.store_existingKey_…`; `LocalFileSystemAttachmentStorageTest.store_existingKey_keepsExistingFile`; `AttachmentReconciliationIntegrationTest.lateWrite_*` |
| 6. Conciliación | 3, 8 | `AttachmentStorageContractTest.inspect_*`, `keysOlderThan_*`; `AttachmentReconciliationIntegrationTest.reconcile_*` |
| 7. EXIF | 6 | `PhotoMetadataStripperTest.*`; `AttachmentUploadIntegrationTest.upload_jpegAndPngWithGps_…` |
| 8. Cuotas | 7 | `AttachmentQuotaTest.*`; `AttachmentUploadIntegrationTest.upload_over*`, `upload_failedAndExpiredRows_…` |
| 9. MOV | 2, 7 | `AttachmentTypeTest.detect_withQuickTimeBrand_returnsMov`, `matchesDeclared_mov_…`; `AttachmentUploadIntegrationTest.upload_realSmallMov_…`; `AttachmentIntegrationTest` (sin cambios) |
| 10. Sin regresión | 2-11 | `DatabaseMigrationTest.migrate_withAttachmentsBeforeReservation_…`; `AttachmentUploadIntegrationTest.listAndDownload_skip…`; las suites de la 005 y la 013 sin cambios; `ModularityTests`, `OpenApiContractTest`, `VolumeDataIntegrationTest`, `verify` |

## Verificación final

- [x] `.\mvnw.cmd -B verify` en verde: `Tests run: 1825, Failures: 0, Errors: 0, Skipped: 0`, BUILD SUCCESS
- [x] Cada criterio tiene su test (tabla anterior; comprobado por el spec-verifier)
- [x] `openapi.json` regenerado (sin cambios al repetirlo); el 201 no cambia; frontend: `lint` sin errores, `build` correcto y 586 tests en verde
- [x] ADR-0028 en `proposed` y en el índice; `workspace.dsl` sin cambios
- [x] Deuda (D-14, D-15 y D-17 resueltas; D-16 y D-24 actualizadas; D-28, D-29 y D-30 nuevas), CHANGELOG y `verificacion.md`
- [x] `spec-verifier` (LISTO; dos menores corregidos) y `/code-review` (sin violaciones duras; riesgos anotados en `verificacion.md`)

## ¿Qué haría fallar esto?

- **El disco borra un objeto que ya existía** → `store_existingKey_keepsExistingFile`.
- **El saneado cambia los ficheros falsos de la 005 o la 013** → `strip_truncatedOrMalformedImage_returnsSameBytes` y las suites de la 005 y la 013.
- **El 201 cambia de esquema** → diff de `openapi.json` y `npm run build`.
- **`NOWAIT` no se traduce a `PessimisticLockingFailureException`** → `upload_sameKeyWhileRowLockedByAnotherTransaction_throwsInProgress`.
- **La conciliación toca una carga activa** → `reconcile_activeReservationsAndReferencedObjects_areNotTouched` y la validación del constructor.
- **Dos relojes rompen Modulith** → cualquier `@SpringBootTest` y `ModularityTests`.
- **El barrido borra ficheros de otras clases de test** → directorio de almacenamiento aislado.

## Riesgos y notas

- **Memoria:** se lee el fichero entero y su copia saneada, unos 40 MiB por subida simultánea; lo acota el límite de multipart.
- **Cuota:** no es estricta si hay subidas simultáneas; se anota al cerrar D-15.
- **Ficheros `.part`:** una caída puede dejar alguno; no se listan y quedan como residuo menor en `verificacion.md`.
- **Saneado distinto entre intentos:** si el código de saneado cambia entre el primer intento y el reintento, la reserva pasa a `FAILED` con log y caduca.
- **Reintento sobre una incidencia ya cerrada:** recibe 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
- **Planificador:** es compartido y de 2 hilos; la conciliación es corta.
- **Desviaciones del ADR-0026:** sin el OK de Nacho no se integra.
