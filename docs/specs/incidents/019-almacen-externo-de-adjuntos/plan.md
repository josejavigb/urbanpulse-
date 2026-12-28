# Plan · 019 · Adjuntos en un almacén externo

Spec: [spec.md](spec.md) · Decisión: [ADR-0031](../../../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md)

Una PR, desde `develop`, con `Closes #198`. **Empieza cuando esté en develop la segunda entrega de la spec 018 (#197)**, que también cambia `AttachmentService`. Los nombres de clases y métodos nuevos son orientativos.

Cada paso empieza con su test en rojo y deja el proyecto compilando y en verde. En los pasos se ejecutan solo los tests afectados; la suite completa, en el paso 4 y al final.

## Pasos

### 1. Configuración y registro del adaptador (criterio 11)

- **Ficheros:**
  - `pom.xml`: `software.amazon.awssdk:s3` y su cliente HTTP síncrono, con la versión en una propiedad. Es la dependencia que aprueba el ADR-0031.
  - `application.yml`: `urbanpulse.storage.active-location` pasa a leer `URBANPULSE_STORAGE_ACTIVE_LOCATION` (por defecto `LOCAL`) y se añade `urbanpulse.storage.s3.*` con las variables de la spec.
  - `incidents/storage/S3AttachmentStorage.java`: clase de paquete, registrada solo si el depósito no está vacío. Una variable vacía cuenta como no configurada, porque Compose las pasa así.
  - `AttachmentStorageSelector`: el error de arranque por falta de adaptador nombra `URBANPULSE_STORAGE_S3_BUCKET`.
- **Tests:** `S3StorageConfigurationTest`, con `ApplicationContextRunner` y sin red:
  - `objectActive_withoutBucket_failsNamingTheVariable`;
  - `localActive_withoutBucket_registersOnlyDisk`;
  - `bucketSet_withUnreachableEndpoint_starts` (el adaptador no llama al almacén al arrancar);
  - `onlyOneCredential_failsAtStartup`, sin el valor de la clave en el mensaje.
- **Verificar:** `./mvnw -Dtest='S3StorageConfigurationTest,AttachmentStorageSelectorTest,ModularityTests' test`
- [x] Hecho

### 2. El adaptador pasa el contrato contra SeaweedFS (criterios 1, 2 y 4)

- **Ficheros:** `S3AttachmentStorage` y, en `src/test`, `SeaweedFsContainer`: un `GenericContainer` de `chrislusf/seaweedfs:4.59` con `server -s3 -dir=/data`, las credenciales por variables de entorno y el puerto 8333.
  - `store`: calcula tamaño y SHA-256 y hace el `PUT` con `If-None-Match: *`.
  - `load` e `inspect`: leen el objeto entero; el tamaño y el SHA-256 salen de los bytes leídos.
  - `keysOlderThan`: recorre todas las páginas dentro de la llamada y devuelve la lista ya completa, como el disco. Así un fallo a mitad salta como `AttachmentStorageUnavailableException`, que es lo que captura la conciliación.
  - `delete`: borrar dos veces no falla.
  - Una clave fuera del espacio de claves se rechaza antes de llamar al almacén.
  - Con una dirección propia se usan rutas del tipo `/<depósito>/<clave>`; en AWS, las normales.
- **Tests:** `S3AttachmentStorageContractTest extends AttachmentStorageContractTest`, sin tocar la batería común, y además:
  - `store_twentyConcurrentWritesOfSameKey_onlyOneCreatesTheObject`;
  - `keysOlderThan_moreThanOnePage_returnsEveryKey`, con 1.001 objetos;
  - `delete_whenStorageFails_throwsAttachmentStorageUnavailable` (lo pide D-24).
- **Verificar:** `./mvnw -Dtest='S3AttachmentStorageContractTest,InMemoryObjectAttachmentStorageContractTest,LocalFileSystemAttachmentStorageContractTest' test`
- [x] Hecho

### 3. Fallos definitivos e inciertos, y tiempos de espera (criterios 3 y 14)

- **Ficheros:** `S3AttachmentStorage`.
  - Traduce los errores según la tabla de "Diseño" de la spec. No conseguir una conexión libre del cliente HTTP también es definitivo: no se ha enviado nada.
  - Escritura: un intento, 2 s para conectar y 60 s en total. Lo demás: 2 s, 5 s por intento, 3 intentos y 15 s en total (ADR-0031 y ADR-0025).
  - Los errores de configuración (credenciales, depósito inexistente) dejan un `error` en el log con el código del proveedor, sin la clave física, el depósito ni las credenciales.
- **Tests:** `S3AttachmentStorageFailureTest`, con un servidor HTTP local que responde lo que pide cada caso y cuenta las peticiones:
  - `store_connectionRefused_isUnavailable`;
  - `store_412_isAlreadyExists`;
  - `store_403_404_429_isUnavailableAndLogsWithoutSecrets`;
  - `store_409_500_503_isOutcomeUnknown`;
  - `store_connectionCutAfterSending_isOutcomeUnknown` y `store_noResponse_isOutcomeUnknown`, con los plazos acortados en el test;
  - `store_anyFailure_sendsASingleRequest`;
  - `load_transientFailure_retriesAndReturnsContent` y `load_noResponse_isUnavailableWithinTheLimit`.
- **Verificar:** `./mvnw -Dtest='S3AttachmentStorage*Test' test`
- [x] Hecho

### 4. `open-in-view: false` en toda la aplicación (criterio 9)

- **Ficheros:** `application.yml` (`spring.jpa.open-in-view: false`). Va en su propio commit, para poder revertirlo solo.
- **Test:** `AttachmentConnectionUsageIntegrationTest.keyedUpload_whileStorageIsWriting_holdsNoConnection`: por HTTP, con el doble detenido dentro de `store`, el pool no tiene conexiones en uso. En rojo antes del cambio.
- **Verificar:** el test y después `./mvnw -B verify` completo, que pidieron Nacho y Juanjo: buscar `LazyInitializationException` en la salida. Si falla otro módulo, se corrige con su dueño; no se arregla aquí.
- [x] Hecho

### 5. Subida sin clave y descarga sin retener la conexión (criterio 9)

- **Ficheros:** `AttachmentService`.
  - `upload` sin clave: deja de ser `@Transactional`. Comprueba acceso, tipo y cuotas, escribe el objeto y solo entonces abre una transacción corta que bloquea el reporte y guarda la fila. El borrado del objeto tras un rollback sigue registrado en esa transacción, y no en un `catch`: si el commit queda en duda, la fila puede existir y no hay que borrar nada.
  - `loadContent`: deja de ser `@Transactional`. Las comprobaciones de estado y de permisos van antes de leer el almacén, como ahora.
- **Tests:** en la misma clase del paso 4, `keylessUpload_whileStorageIsWriting_holdsNoConnection` y `download_whileStorageIsReading_holdsNoConnection`. Siguen en verde sin cambios `upload_whenTransactionRollsBack_deletesStoredFile` y `upload_withActiveObject_whenTransactionRollsBack_deletesFromObjectStore`.
- **Verificar:** `./mvnw -Dtest='Attachment*Test,Incident*Test,CitizenReportAccessIntegrationTest,TechnicianIncidentAccess*Test' test`
- [x] Hecho

### 6. `LOCAL` y `OBJECT` a la vez, y permisos (criterios 5, 6 y 7)

- **Ficheros:** solo tests: `S3AttachmentIntegrationTest`, con PostgreSQL y SeaweedFS reales.
- **Tests:**
  - `upload_withLegacyLocalAttachment_keepsBothAndEachDownloadsItsBytes`, con el SHA-256 de cada uno;
  - `backToLocal_newOnesGoToDiskAndObjectOnesStillDownload`;
  - `download_asOtherCitizen_returns404ForBothLocations`, y tras unir dos incidencias, tampoco el otro reportante;
  - `download_withRange_returns206` para los dos almacenes;
  - `directRequestWithoutCredentials_returns403`.
- **Verificar:** `./mvnw -Dtest='S3AttachmentIntegrationTest,AttachmentStorageLocationIntegrationTest' test`
- [x] Hecho

### 7. Almacén caído, que no responde o que corta (criterios 8, 9 y 10)

- **Ficheros:** solo tests, con fallos de red de verdad: `S3StorageOutageIntegrationTest` y, para la pantalla, el test que ya tiene `NewIncidentPage`.
- **Tests:**
  - `storageStopped_incidentIs201_uploadIs503_andRetryStoresOnce`, con clave y sin ella: una fila y un objeto al final;
  - `storageHangs_moreRequestsThanPoolConnections_newIncidentIs201WithoutWaiting`: pool de 2 conexiones, un puerto que acepta y no responde, y más subidas (con y sin clave) y descargas que conexiones;
  - `responseLostAfterStoring_withKey_returns202AndReconciliationPublishes`, sin una segunda escritura;
  - `responseLostAfterStoring_withoutKey_returns503AndOrphanIsSweptAfterGrace`.
  - Los dos últimos usan un proxy TCP mínimo en el test, que reenvía la petición a SeaweedFS y corta antes de devolver la respuesta.
  - Frontend: comprobar que un test ya cubre el aviso del fichero que ha fallado y el enlace al detalle; si no, añadirlo.
- **Verificar:** `./mvnw -Dtest='S3StorageOutageIntegrationTest,AttachmentReconciliation*Test' test` y `cd frontend && npm test -- --run NewIncidentPage`
- [x] Hecho

### 8. SeaweedFS en Docker Compose (criterio 12)

- **Ficheros:** `docker-compose.yml`, `.env.example`.
  - Servicio `object-store`: `chrislusf/seaweedfs:4.59`, perfil `app`, volumen `urbanpulse_objects` y sin puertos publicados. El backend no lo espera para arrancar.
  - Arranca con `mini -bucket=…` en lugar de `server -s3`, para que los depósitos existan antes de la primera subida. Los tests usan el mismo modo.
  - El backend recibe `URBANPULSE_STORAGE_ACTIVE_LOCATION` (por defecto `OBJECT`), la dirección, el depósito (`urbanpulse-attachments`) y las credenciales, con valores solo para local, como los de PostgreSQL. Conserva el volumen `urbanpulse_attachments` para los adjuntos anteriores.
  - **Pendiente:** añadir las variables a `.env.example`. Mientras, están en `docs/deployment.md` y Compose trae valores para local.
- **Test:** `scripts/performance/kit/compose.test.mjs`, que lee `docker compose config` como ya hace `services/external-data/compose.test.mjs`: sin perfiles solo salen `postgres` y `mailpit`; con `app`, `object-store` tiene versión fija, volumen y ningún puerto. Al estar en `kit/`, el CI ya lo ejecuta.
- **Verificar:** el test, y a mano: `docker compose --profile app up -d --build`, subir una foto, recrear los contenedores con `docker compose --profile app up -d --force-recreate backend object-store` y descargarla. **Nunca `docker compose down -v`.**
- **Resultado a mano (2026-12-28):** en un proyecto de Compose aparte, la foto quedó en `OBJECT`, y tras recrear `backend` y `object-store` se descargó con los mismos bytes. El almacén responde 403 sin credenciales.
- [x] Hecho

### 9. Volumen y depósito propios en las mediciones (criterio 13)

- **Ficheros:** `docker-compose.yml`, `scripts/performance/run.sh`, `scripts/performance/README.md`.
  - El volumen de adjuntos del backend pasa a ser `${BACKEND_ATTACHMENTS_VOLUME:-urbanpulse_attachments}`, y se declara `urbanpulse_bench_attachments`.
  - `run.sh` arranca el backend con ese volumen y con el depósito `urbanpulse-bench-attachments`, y arranca también `object-store`.
  - **La conciliación no se toca:** sigue cada 10 minutos, igual que al medir la línea base de la `v0.2.0`, y `run.sh` ya espera al reposo antes de cada operación.
  - Quien arranque a mano el backend contra `urbanpulse_bench` tiene que poner las mismas dos variables: se explica en el README.
- **Tests:** en `compose.test.mjs`, con las variables de `run.sh`: `benchBackend_usesItsOwnVolumeAndBucket`, `benchBackend_keepsReconciliationEnabled` y `defaultBackend_usesTheUsualVolumeAndBucket`.
- **Verificar:** el test y, a mano, con el backend de siempre: subir una foto a cada almacén, envejecer la del disco más de 24 h con `touch`, lanzar `run.sh` con una operación, esperar a una pasada de la conciliación y volver al backend de siempre. Las dos se descargan. Usa la plantilla `urbanpulse_ref_10000` que ya existe, sin regenerarla.
- **Resultado a mano (2026-12-28):** una foto en cada almacén, la del disco envejecida 3 días. `run.sh` midió `my_incidents` (1.200 peticiones, 0 errores). La pasada de la conciliación borró un fichero sin fila puesto a propósito en el volumen de las mediciones y nada más. De vuelta al backend de siempre, las dos fotos se descargaron con los mismos bytes.
- [x] Hecho

### 10. Documentación y cierre (criterio 15)

- **Ficheros:**
  - `docs/deployment.md`: variables, permisos mínimos en AWS, un depósito por base de datos (también al restaurar una copia) y qué volumen hay que conservar.
  - `docs/development.md`: el almacén local.
  - `workspace.dsl` y `docs/architecture.md`: "Almacén de objetos" pierde el tag `Futuro`.
  - `AGENTS.md`: ADR-0031 implantado.
  - `docs/specs/incidents/deuda-tecnica.md`: D-12 y D-24 resueltas; D-41, D-42 y D-43 nuevas; D-31 sigue abierta.
  - Javadoc de `AttachmentStorage` y `AttachmentService`, `CHANGELOG.md` y la spec en `implementada`.
- **Verificar:** la verificación final.
- [x] Hecho

## Cambios en otros bloques

- **Nacho (P1):** `docker-compose.yml`, `run.sh` y `application.yml` (`open-in-view`). Revisa los pasos 4, 8 y 9.
- **Todos:** `open-in-view: false`, comprobado con la suite completa en el paso 4.
- **Juanjo (P5):** ninguno. Las fotos de contexto (F-A y F-B) son de su bloque y no pasan a este almacén.
- **Contrato, migraciones y frontend:** sin cambios.

## Trazabilidad de criterios

| Criterio | Paso | Tests |
|---|---|---|
| 1. Contrato del puerto | 2 | `S3AttachmentStorageContractTest` |
| 2. Escrituras simultáneas | 2 | `store_twentyConcurrentWritesOfSameKey_…` |
| 3. Definitivo o incierto, un intento | 3 | `S3AttachmentStorageFailureTest` |
| 4. Más de 1.000 objetos | 2 | `keysOlderThan_moreThanOnePage_…` |
| 5. Anteriores y nuevos | 6 | `upload_withLegacyLocalAttachment_…` |
| 6. Vuelta a `LOCAL` | 6 | `backToLocal_…` |
| 7. Permisos y acceso directo | 6 | `download_asOtherCitizen_…`, `directRequestWithoutCredentials_…` |
| 8. Almacén parado | 7 | `storageStopped_…` y el test de `NewIncidentPage` |
| 9. Almacén que no responde | 4, 5, 7 | `AttachmentConnectionUsageIntegrationTest`, `storageHangs_…` |
| 10. Corte tras guardar | 7 | `responseLostAfterStoring_…` |
| 11. Configuración | 1 | `S3StorageConfigurationTest` |
| 12. Compose | 8 | `compose.test.mjs` y prueba manual |
| 13. Mediciones | 9 | `compose.test.mjs` y prueba manual |
| 14. Sin secretos ni claves físicas | 1, 3 | `onlyOneCredential_…`, `store_403_404_429_…LogsWithoutSecrets` y revisión de las métricas |
| 15. Sin regresiones | 4, 10 | `./mvnw -B verify`, `ModularityTests`, `OpenApiContractTest` |

## Verificación final

- [x] `./mvnw -B verify` en verde (2026-12-28, con `develop` fusionado: `Tests run: 3189, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`, 31:16 min). Tras los arreglos de la revisión, los tests afectados: `Tests run: 284, Failures: 0, Errors: 0, Skipped: 0`
- [x] `node --test scripts/performance/kit/compose.test.mjs` en verde
- [x] Cada criterio de aceptación tiene su test (tabla anterior)
- [x] `docs/api/openapi.json` sin cambios
- [x] `workspace.dsl` actualizado
- [x] Revisión contra la spec y del diff

## ¿Qué haría fallar esto?

- **El SDK reintenta la escritura por su cuenta** → `store_anyFailure_sendsASingleRequest`.
- **El SDK añade por defecto sumas de comprobación que SeaweedFS no entienda** → el contrato del paso 2. Se piden solo cuando son obligatorias.
- **Algún módulo leía datos diferidos fuera de su transacción** → la suite completa del paso 4.
- **La subida sin clave borra un objeto cuya fila sí se guardó** → el borrado va ligado al rollback, no a cualquier excepción.
- **La conciliación borra objetos de otra base de datos** → un depósito por base de datos (paso 9 y `docs/deployment.md`).
- **`latest` cambia el comportamiento del almacén** → versión fija, comprobada en `compose.test.mjs`.

## Riesgos y notas

- **Objeto sin fila:** si el proceso cae entre escribir el objeto y guardar la fila, lo borra la conciliación tras el plazo de gracia, como hoy.
- **Conciliación con el almacén sin responder:** cada reserva `PENDING` puede tardar hasta 15 s, con una conexión y uno de los dos hilos del planificador ocupados. Hoy el frontend no envía la clave (D-31), así que apenas hay reservas. Al cerrar D-31 conviene cortar la pasada en el primer fallo del almacén.
- **Fechas:** la API S3 da el instante de guardado en segundos. No afecta: los plazos son de horas.
- **Memoria:** hasta 20 MiB por descarga simultánea (D-42).
- **Amazon S3:** solo se comprueba en el despliegue (#247).
