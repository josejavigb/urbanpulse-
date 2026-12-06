# Plan · 013 · Contrato del almacenamiento de adjuntos con un proveedor simulado

Spec: [spec.md](spec.md) · [Issue #198](https://github.com/josejavigb/urbanpulse-/issues/198)

La spec está aprobada (2026-12-04). Este plan no cambia su alcance. Los comandos son para Windows, desde la raíz del repositorio. La PR usa `Refs #198`.

## Punto de partida

- `AttachmentStorage` (`incidents/storage/AttachmentStorage.java`) tiene `store`, `load` y `delete`, y un único adaptador: `LocalFileSystemAttachmentStorage` (`@Component`, constructor de paquete con la raíz). `AttachmentService` es su único usuario en producción y recibe un solo `AttachmentStorage`.
- `AttachmentService.upload` (líneas 69-79) escribe con `storage.store`, registra una `TransactionSynchronization` que borra con `storage.delete(storageKey)` si la transacción se deshace, y guarda con `Attachment.store(...)`. `loadContent` (línea 124) lee con `storage.load(attachment.getStorageKey())`.
- `LocalFileSystemAttachmentStorage.load` (línea 46) devuelve un `PathResource` perezoso y `AttachmentController.download` (líneas 73-82) responde 200 con él: hoy un fallo al leer saldría con la cabecera ya enviada. `store` traduce el `IOException` a `UncheckedIOException` (500 `INTERNAL_ERROR`).
- `Attachment` (`incidents/domain/Attachment.java`) no tiene ubicación. La tabla se creó en `V202610251656__incidents_create_attachments.sql`.
- Los errores de dominio extienden `shared.DomainException` (estado HTTP, `code`, mensaje). El contrato de adjuntos en `docs/api/openapi.json` solo declara 200 y 201 (`AttachmentController` solo tiene `@ApiResponse(responseCode = "201")`), así que el 503 hay que declararlo con `@ApiResponse`, como `lifecycle/web/AssignmentController`.
- Tests existentes que se amplían: `LocalFileSystemAttachmentStorageTest` (se conserva), `AttachmentServiceTest` (mock de `AttachmentStorage`), `AttachmentIntegrationTest` (disco real y PostgreSQL), `AttachmentControllerTest`, `AttachmentTest` y `DatabaseMigrationTest`.
- Nadie fuera de `incidents` usa `AttachmentStorage`, `Attachment` ni `AttachmentService` (comprobado con `grep` en `src/main` y `src/test`), y `scripts/` solo habla con la API. La columna nueva tiene valor por defecto, así que ningún `insert` existente cambia.

## Pasos

### 1. Puerto con contrato: batería, excepción y adaptador de disco

- Ficheros:
  - `incidents/domain/StorageLocation.java` (enumerado `LOCAL`, `OBJECT`).
  - `incidents/storage/AttachmentStorageUnavailableException.java` (extiende `DomainException`: 503, `ATTACHMENT_STORAGE_UNAVAILABLE`; en `incidents.storage`, junto al puerto que la lanza).
  - `incidents/storage/AttachmentStorage.java` (añade `StorageLocation location()`).
  - `incidents/storage/LocalFileSystemAttachmentStorage.java`: `location()` devuelve `LOCAL`; el `IOException` al escribir la copia, y al abrir en `load`, se traduce a `AttachmentStorageUnavailableException`; `load` abre y cierra el fichero dentro de la llamada para detectar el fallo antes de devolver el `Resource` (que sigue siendo un `PathResource` releíble para `Range`).
  - Tests: `src/test/java/com/urbanpulse/backend/incidents/storage/AttachmentStorageContractTest.java` (clase abstracta con los casos del criterio 1 y los ganchos `storage()` y `makeStorageUnavailable()`) y `LocalFileSystemAttachmentStorageContractTest.java` (subclase del disco; para provocar el fallo sustituye la raíz por un fichero normal, que funciona igual en Windows).
- Primero en rojo: antes de tocar el adaptador, el caso "fallo al escribir" demuestra el supuesto `[INFERIDO]` de la spec (hoy sale `UncheckedIOException`) y el caso "fallo en `load`" demuestra que hoy no se detecta.
- Test que lo demuestra (criterio 1):
  - `AttachmentStorageContractTest`: `storeThenLoad_returnsSameBytesAndSha256`, `load_unknownKey_failsWithIdentifiableError`, `delete_isIdempotent`, `keyOutsideKeySpace_isRejected`, `store_whenStorageFails_throwsAttachmentStorageUnavailable`, `load_whenStorageFails_throwsAttachmentStorageUnavailableInsideLoad` (el fallo salta en `load`, antes de leer el `Resource`).
  - `LocalFileSystemAttachmentStorageTest` se conserva sin debilitarlo; hoy no prueba `load` con una clave inexistente.
  - `load` de una clave inexistente lanza `AttachmentContentMissingException` (nueva, en `incidents.storage`, no `DomainException`: sale como 500 `INTERNAL_ERROR`; decisión 5 de la spec).
- Verificar: `.\mvnw.cmd -B -Dtest='LocalFileSystemAttachmentStorageContractTest,LocalFileSystemAttachmentStorageTest' test`
- [x] Hecho

### 2. Proveedor simulado y su batería

- Ficheros:
  - `src/test/java/com/urbanpulse/backend/incidents/storage/InMemoryObjectAttachmentStorage.java`: `location()` devuelve `OBJECT`; claves opacas; creación condicional (`store` sobre una clave existente no la sobrescribe y falla); ganchos para fallar en `store`, `load` y `delete` (`failOn(...)`, `recover()`), y contadores de llamadas por operación para los tests de integración.
  - `src/test/java/com/urbanpulse/backend/incidents/storage/InMemoryObjectAttachmentStorageContractTest.java` (subclase de `AttachmentStorageContractTest`).
- Test que lo demuestra (criterio 1): los mismos casos del paso 1, ahora contra el doble. Además, `InMemoryObjectAttachmentStorageContractTest.store_existingKey_doesNotOverwrite` (creación condicional del doble) y `failOn_delete_throwsAttachmentStorageUnavailable`.
- Verificar: `.\mvnw.cmd -B -Dtest='InMemoryObjectAttachmentStorageContractTest,LocalFileSystemAttachmentStorageContractTest' test`
- [x] Hecho

### 3. Migración y entidad

- Ficheros:
  - `src/main/resources/db/migration/V202612051810__incidents_add_attachment_storage_location.sql`: `alter table attachments add column storage_location varchar(16) not null default 'LOCAL'` y `constraint attachments_storage_location_check check (storage_location in ('LOCAL', 'OBJECT'))`. Posterior a `V202612031200` (PR #280) y a `V202612041800` (PR #284); no se edita ninguna migración integrada.
  - `incidents/domain/Attachment.java`: campo `storageLocation` (`@Enumerated(EnumType.STRING)`, `nullable = false`, `length = 16`) y parámetro nuevo en `Attachment.store(...)`.
  - Tests: `DatabaseMigrationTest` y `AttachmentTest`; hay que actualizar las llamadas a `Attachment.store` en `AttachmentTest` y `AttachmentServiceTest` (mecánico).
- Test que lo demuestra:
  - Criterio 2: `DatabaseMigrationTest.migrate_withExistingAttachments_setsStorageLocationLocalAndKeepsSha256` (nuevo; sigue el patrón de `migrate_withRowsBeforeCategoryId_...` con `flywayFor(schema).target(...)`: migra hasta `202611031200`, inserta una incidencia y dos adjuntos, migra del todo y comprueba `storage_location = 'LOCAL'` y que `sha256`, `storage_key` y `size_bytes` no cambian).
  - `DatabaseMigrationTest.attachmentsStorageLocationCheck_afterMigrations_allowsOnlyLocalAndObject` (nuevo, como `attachmentsContentTypeCheck_...`).
  - `AttachmentTest.store_withLocation_keepsStorageLocation`.
  - Arranque con `ddl-auto: validate`: lo ejercita cualquier `@SpringBootTest` (`AttachmentIntegrationTest`).
- Verificar: `.\mvnw.cmd -B -Dtest='DatabaseMigrationTest,AttachmentTest,AttachmentIntegrationTest' test`
- [x] Hecho

### 4. Selector de almacén y `AttachmentService`

- Ficheros:
  - `incidents/storage/AttachmentStorageSelector.java` (`@Component`): recibe `List<AttachmentStorage>` y el activo (`@Value("${urbanpulse.storage.active-location:LOCAL}")`); `active()` y `forLocation(StorageLocation)` (falla al arrancar si el activo no tiene adaptador y, al pedir una ubicación sin adaptador, lanza `AttachmentStorageUnavailableException`).
  - `incidents/AttachmentService.java`: sustituye `AttachmentStorage storage` por el selector. `upload` escribe con `active()`, guarda su `location()` en la fila y registra el rollback con **el mismo adaptador** (variable local capturada). `loadContent` lee con `forLocation(attachment.getStorageLocation())`, después de la comprobación de acceso.
  - `src/main/resources/application.yml`: `urbanpulse.storage.active-location: LOCAL`, con un comentario en español.
  - Test: `AttachmentServiceTest` (el selector se construye con adaptadores simulados con Mockito).
- Test que lo demuestra:
  - Criterio 3 (unidad): `upload_withActiveObject_storesInObjectAndSavesObjectLocation`, `loadContent_readsFromTheRowLocation` (fila `LOCAL` con el activo `OBJECT`, y al revés).
  - Criterio 4 (unidad): ampliar `loadContent_whenIncidentNotVisible_throwsAttachmentNotFound` con `verifyNoInteractions` de los dos adaptadores.
  - Criterio 5 (unidad): `upload_whenStoreFails_propagates503AndSavesNothing` (`verify(attachmentRepository, never()).save(any())`).
  - Criterio 8: ampliar `upload_whenTransactionRollsBack_deletesStoredFile` y añadir `upload_withActiveObject_whenRollsBack_deletesFromObjectNotLocal`; `upload_whenTransactionCommits_keepsStoredFile` se conserva.
  - Los tests existentes de `AttachmentServiceTest` (spec 005 y 008) siguen en verde.
- Verificar: `.\mvnw.cmd -B -Dtest='AttachmentServiceTest,AttachmentIntegrationTest' test`
- [x] Hecho

### 5. Respuesta 503 en el controlador y contrato OpenAPI

- Ficheros: `incidents/web/AttachmentController.java` (`@ApiResponse(responseCode = "503", ...)` con `ProblemDetail` en `upload` y en `download`; no hay más cambios: la excepción ya es un `DomainException`), `src/test/.../incidents/web/AttachmentControllerTest.java` y `docs/api/openapi.json`.
- Test que lo demuestra:
  - Criterios 5 y 7 (web): `AttachmentControllerTest.upload_whenStorageUnavailable_returns503ProblemDetail` y `download_whenStorageUnavailable_returns503ProblemDetail` (el servicio simulado lanza la excepción; se comprueba el estado, el `code` y el `requestId`).
  - Decisión 5 (web): `AttachmentControllerTest.download_whenContentMissing_returns500InternalError` (el servicio simulado lanza `AttachmentContentMissingException`; 500 `INTERNAL_ERROR` sin detalles).
  - `OpenApiContractTest` tras regenerar: el diff solo añade las dos respuestas 503.
- Verificar:
  - `.\mvnw.cmd -B -Dtest=AttachmentControllerTest test`
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
  - `git diff docs/api/openapi.json` (solo las dos respuestas 503 en los dos caminos)
  - `.\mvnw.cmd -B -Dtest=OpenApiContractTest test`
- [x] Hecho

### 6. Integración de punta a punta con el proveedor simulado

- Ficheros: `src/test/.../incidents/AttachmentStorageLocationIntegrationTest.java` (nueva: es la única clase de integración nueva, porque necesita otro contexto con `urbanpulse.storage.active-location=OBJECT` y el doble registrado como bean con una `@TestConfiguration`; `AttachmentIntegrationTest` tiene que seguir con el activo en disco). Reutiliza el estilo de `AttachmentIntegrationTest` (`@SpringBootTest`, `@AutoConfigureMockMvc`, `TestcontainersConfiguration`, `CurrentUserService` simulado); si los ayudantes `as(...)` y `createIncidentFor(...)` no se pueden compartir sin tocar esa clase, se repiten los mínimos.
- Test que lo demuestra:
  - Criterio 3: `upload_withActiveObject_keepsLegacyLocalAttachmentAndBothDownloadWithOwnBytes` (sube uno con el almacén activo `LOCAL` insertando la fila con `storage_location = 'LOCAL'` y el fichero en el disco configurado; sube otro con `OBJECT`; el listado devuelve los dos y cada descarga coincide en bytes y SHA-256 con su almacén).
  - Criterio 4: `download_asOtherCitizen_returns404ForLocalAndObjectWithoutTouchingStorage` (contador de `load` del doble a cero; el dueño y un `OPERATOR` los descargan).
  - Criterio 5: `upload_whenStoreFails_returns503AndKeepsIncidentAndFirstAttachment`.
  - Criterio 6: `upload_retryAfterRecovery_createsExactlyOneNewAttachment` (tras `recover()`, el listado tiene exactamente dos y la incidencia no cambia).
  - Criterio 7: `download_whenObjectStoreLoadFails_returns503NotEmpty200`.
  - Criterio 8: `upload_withActiveObject_whenTransactionRollsBack_deletesFromObjectStore` (el doble queda sin objetos).
- Verificar: `.\mvnw.cmd -B -Dtest=AttachmentStorageLocationIntegrationTest test`
- [x] Hecho

### 7. Cierre

- Ficheros:
  - `CHANGELOG.md` (en `[Unreleased]`: bajo **Added**, la ubicación de cada adjunto, el contrato del puerto con proveedor simulado y el 503 `ATTACHMENT_STORAGE_UNAVAILABLE`; spec `incidents/013`, issue #198).
  - `docs/specs/incidents/deuda-tecnica.md`: fila **D-24** nueva y fila D-12 actualizada, con las columnas de `AGENTS.md` (ID, Decisión, Por qué, Riesgo si no se revisa, Revisar cuando, Se resuelve con, Origen (spec), Estado). D-24 está libre: el último ID en `develop` es D-23.
  - `docs/specs/incidents/013-almacenamiento-de-adjuntos/spec.md` (`estado: implementada`) y este plan con la evidencia.
- Verificación:
  - `.\mvnw.cmd -B verify`
  - `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test` (solo si queda diferencia) y `git diff docs/api/openapi.json`
  - Subagente `spec-verifier` con la ruta de la spec y después `/code-review` sobre el diff.
- [x] Hecho

## Cambios en otros bloques

Ninguno. `AttachmentStorage`, `Attachment` y `AttachmentService` solo se usan dentro de `incidents` (`grep` en `src/main` y `src/test`); ningún otro módulo construye ni consume sus tipos, y `scripts/` solo usa la API. `ModularityTests` no debería cambiar: la excepción y el selector son internos de `incidents.storage`.

## Trazabilidad de criterios

| Criterio | Paso | Test |
|---|---|---|
| 1. Contrato del puerto | 1 y 2 | `AttachmentStorageContractTest` (casos) ejecutado por `LocalFileSystemAttachmentStorageContractTest` e `InMemoryObjectAttachmentStorageContractTest`; `LocalFileSystemAttachmentStorageTest` se conserva |
| 2. Adjuntos existentes | 3 | `DatabaseMigrationTest.migrate_withExistingAttachments_setsStorageLocationLocalAndKeepsSha256`; `AttachmentIntegrationTest.download_ownAttachment_returnsSameBytesAndHeaders` (sin cambios) |
| 3. Lectura de anteriores y nuevos | 4 y 6 | `AttachmentServiceTest.upload_withActiveObject_...`, `loadContent_readsFromTheRowLocation`; `AttachmentStorageLocationIntegrationTest.upload_withActiveObject_keepsLegacyLocalAttachmentAndBothDownloadWithOwnBytes` |
| 4. Denegación a terceros | 4 y 6 | `AttachmentServiceTest.loadContent_whenIncidentNotVisible_throwsAttachmentNotFound` (ampliado); `AttachmentStorageLocationIntegrationTest.download_asOtherCitizen_returns404ForLocalAndObjectWithoutTouchingStorage` |
| 5. Fallo al subir tras el alta | 4, 5 y 6 | `AttachmentServiceTest.upload_whenStoreFails_propagates503AndSavesNothing`; `AttachmentControllerTest.upload_whenStorageUnavailable_returns503ProblemDetail`; `AttachmentStorageLocationIntegrationTest.upload_whenStoreFails_returns503AndKeepsIncidentAndFirstAttachment` |
| 6. Reintento solo del fichero fallido | 6 | `AttachmentStorageLocationIntegrationTest.upload_retryAfterRecovery_createsExactlyOneNewAttachment` |
| 7. Almacén caído al descargar | 1, 5 y 6 | `AttachmentStorageContractTest.load_whenStorageFails_throwsAttachmentStorageUnavailableInsideLoad`; `AttachmentControllerTest.download_whenStorageUnavailable_returns503ProblemDetail`; `AttachmentStorageLocationIntegrationTest.download_whenObjectStoreLoadFails_returns503NotEmpty200` |
| 8. Sin regresión | 3, 4, 5, 6 y 7 | `AttachmentServiceTest.upload_whenTransactionRollsBack_deletesStoredFile` y `upload_withActiveObject_whenRollsBack_deletesFromObjectNotLocal`; `AttachmentStorageLocationIntegrationTest.upload_withActiveObject_whenTransactionRollsBack_deletesFromObjectStore`; `AttachmentIntegrationTest` (spec 005 y 008), `ModularityTests`, `OpenApiContractTest` y `.\mvnw.cmd -B verify` |

## Verificación final

- [x] `.\mvnw.cmd -B verify` en verde: `Tests run: 1675, Failures: 0, Errors: 0, Skipped: 0`, BUILD SUCCESS (con develop integrado y la migración renombrada a `V202612051810`)
- [x] Cada criterio de aceptación tiene su test (tabla anterior)
- [x] `docs/api/openapi.json` regenerado y con solo las dos respuestas 503 añadidas
- [x] `workspace.dsl` y ADR sin cambios: no hay contenedores, relaciones ni decisión nueva (el ADR-0010 sigue aceptado y el derivado del DD-005 queda fuera)
- [x] D-24 añadida y D-12 actualizada en `docs/specs/incidents/deuda-tecnica.md`; entrada en `[Unreleased]` de `CHANGELOG.md`
- [x] `spec-verifier` (LISTO; dos hallazgos menores corregidos) y `/code-review` (0 violaciones duras, 0 fallos de implementación)

## ¿Qué haría fallar esto?

- `load` abre el fichero y el `Resource` devuelto ya no se puede releer para `Range` → se detecta con `AttachmentControllerTest.download_withRange_returns206` y `AttachmentIntegrationTest.download_ownAttachment_returnsSameBytesAndHeaders`.
- La clave inexistente en `load` acaba en 503 o en un 200 vacío en lugar de 500 → se detecta en el caso `load_unknownKey_failsWithIdentifiableError` del paso 1 y en el test web del paso 5.
- Un `AttachmentService` con dos adaptadores confunde el de rollback → se detecta con `upload_withActiveObject_whenRollsBack_deletesFromObjectNotLocal`.
- La migración choca en orden con las de las PR #280 y #284 → se detecta con `DatabaseMigrationTest` y con `.\mvnw.cmd -B verify` al rebasar sobre `develop`; el nombre `V202612051810` es posterior a las dos.
- Otro contexto de Spring recoge por error el doble de test → no debería: solo lo registra la `@TestConfiguration` de `AttachmentStorageLocationIntegrationTest`.

## Riesgos y notas

- **Qué hace `load` con una clave inexistente.** Decidido (spec, decisión 5): `AttachmentContentMissingException` y 500 `INTERNAL_ERROR`, no reintentable. El paso 5 añade un caso web que lo comprueba.
- **Fallo de lectura del origen en `store`.** `LocalFileSystemAttachmentStorageTest.store_whenReadFails_leavesNoPartialFile` espera `UncheckedIOException` cuando falla el flujo de entrada (el cliente corta la subida), que no es un fallo del almacén. `Files.copy` no distingue si falló la lectura o la escritura: la implementación envuelve el flujo de entrada para saber de qué lado vino el `IOException`. Ese test no se debilita; si el envoltorio resulta desproporcionado, se **para** y se propone cambiar el plan.
- **Fallo al borrar en el disco.** Con la raíz sustituida por un fichero, `Files.deleteIfExists` puede no lanzar en todas las plataformas. Si no se puede provocar de forma portable, el caso de borrar con fallo se prueba solo en el doble (`failOn_delete_...`) y se dice en el test.
- Fuera de alcance, como en la spec: adaptador real, `Idempotency-Key`, conciliación de resultados inciertos y fallos a mitad de transferencia (#199, #200).
