# Plan · 018 · Reportes del ciudadano y una incidencia operativa común

Spec: [spec.md](spec.md) · Decisión: [ADR-0029](../../../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md)

Dos PR (decisión 2 de la spec).

- **PR 1 (pasos 1 a 5).** Modelo, migración y alta. No cambia nada visible ni toca el acceso de `IncidentService`, así que puede empezar ya.
- **PR 2 (pasos 6 a 13).** Unir, separar, el acceso por reporte, la fachada para P3 y P4 y la lista de reportes para el personal. #346 ya está en develop y el ADR-0029 está aceptado (2026-12-20), así que no espera a nadie. La parte de `lifecycle` (José) y la de `search` (Javi) empiezan cuando esta PR esté en develop.

Cada paso empieza con su test en rojo y deja el proyecto compilando y en verde.

## PR 1 · Modelo y migración

### 1. Migración `reports` y `report_id`

- **Ficheros:** `src/main/resources/db/migration/V<ts>__incidents_create_reports.sql`.
  - Crea `reports` con las columnas e índices de "Datos" de la spec.
  - Añade `attachments.report_id` y `comments.report_id`, nulos y con FK.
  - Relleno: un reporte por incidencia (`id` = el de la incidencia), copiado de la fila. Pone `report_id` en los adjuntos con `uploader_id = reporter_id` y en los comentarios con `author_id = reporter_id`.
- **Test** (criterio 1): `DatabaseMigrationTest.migrate_withIncidentsAttachmentsAndComments_createsOneReportPerIncident`. Usa el patrón `flywayFor(schema).target(...)`:
  - migra hasta la versión anterior;
  - inserta incidencias con adjuntos y comentarios del reportante y del personal;
  - migra a la última;
  - comprueba los reportes (mismo id, autor, texto, punto, dirección y fecha), los `report_id` (llenos o nulos según el autor) y que los recuentos no cambian.
- **Verificar:** `./mvnw -Dtest=DatabaseMigrationTest test`
- [x] Hecho. `V202612131000__incidents_create_reports.sql`. El test nuevo falló antes de crear la migración (`relation "legacy_rows.reports" does not exist`); `DatabaseMigrationTest`, 55 tests en verde.

### 2. Entidad `Report` y repositorio

- **Ficheros:** `incidents/domain/Report.java`, `incidents/domain/ReportRepository.java`, y `report_id` en `Attachment` y `Comment`.
  - `Report.of(Incident)` copia los datos del reporte con el mismo id.
  - Inmutable salvo `incident_id`, que no se usa hasta la PR 2.
- **Test:** `ReportTest`, unitario: `of` copia todos los campos y el id. Con `ddl-auto: validate`, cualquier test de contexto falla si la entidad no coincide con la migración.
- **Verificar:** `./mvnw -Dtest='ReportTest,IncidentUuidIntegrationTest' test`
- [x] Hecho. `Report`, inmutable salvo `incidentId` y `normalizedAddress`, con `of(Incident)`; si la incidencia aún no tiene id, falla. `ReportTest` (2) e `IncidentUuidIntegrationTest` (7, que valida el esquema) en verde. `report_id` se mapea en `Attachment` y `Comment` en el paso 4, cuando se usa.

### 3. El alta crea también el reporte

- **Ficheros:** `IncidentService.create`, que guarda el `Report` con el id de la incidencia en la misma transacción. `IncidentCreated`, la auditoría, la métrica y la respuesta 201 no cambian.
- **Tests** (criterio 3):
  - `IncidentApiIntegrationTest.create_alsoCreatesReportWithSameIdAndAuthor`;
  - `IncidentServiceTest.create_savesReportInSameTransaction`: si falla al guardar el reporte, no queda la incidencia ni se publica el evento.
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,IncidentApiIntegrationTest,IncidentCreatedEventIntegrationTest' test`
- [x] Hecho. `create` guarda el reporte con `entityManager.persist(Report.of(...))`, antes de publicar. Se usa `persist` porque `save`, con el id asignado, hace antes un SELECT. No se toca el constructor de `IncidentService`, para no chocar con #346.
  - Fallaron antes del cambio:
    - `IncidentServiceTest.create_withValidCommand_persistsReportWithSameIdAndAuthor`;
    - `IncidentServiceTest.create_whenReportCannotBeSaved_publishesNothing`;
    - `IncidentApiIntegrationTest.create_alsoCreatesReportWithSameIdAndAuthor`.
  - Tests existentes adaptados: los 4 `save` simulados de `IncidentServiceTest` devuelven ahora la incidencia con id, como el repositorio real (`savedWithId`), sin cambiar ninguna aserción.
  - Resultado: 70 tests en verde, también los del evento y la auditoría del alta.

### 4. Los aportes del reportante guardan su `report_id`

- **Ficheros:** `CommentService.add` y `AttachmentService` (con y sin `Idempotency-Key`).
  - Si el autor es el reportante, `report_id` = el reporte de la incidencia; si es el personal, nulo.
  - Con un reporte por incidencia, el reporte del autor es el de la incidencia. No cambia ninguna comprobación de acceso.
- **Tests:**
  - `CommentIntegrationTest.add_byReporterStoresReportId_byStaffLeavesItNull`;
  - `AttachmentIntegrationTest.upload_byReporterStoresReportId_byStaffLeavesItNull`.
- **Verificar:** `./mvnw -Dtest='CommentIntegrationTest,AttachmentIntegrationTest,AttachmentUploadIntegrationTest' test`
- [x] Hecho.
  - `Comment.post` y `Attachment.store` y `reserve` reciben `reportId`. `PreparedUpload` lo lleva por los dos caminos de subida (`forReport`).
  - `IncidentService.reportOf` da el id de la incidencia si el autor es el reportante, o nulo. Lleva un comentario `ponytail`: la PR 2 lo busca en `reports`.
  - Fallaron antes del cambio:
    - `CommentIntegrationTest.add_byReporterStoresReportId_byStaffLeavesItNull`;
    - `AttachmentIntegrationTest.upload_byReporterStoresReportId_byStaffLeavesItNull`, con clave y sin ella.
  - Tests existentes adaptados: las llamadas a las factorías en 6 clases de test añaden `null` como reporte, sin cambiar ninguna aserción.
  - Resultado: 156 tests en verde.

### 5. Datos de volumen y cierre de la PR 1

- **Ficheros:**
  - `scripts/volume-data/sql/20-incidents.sql`: añade los reportes;
  - `scripts/volume-data/sql/verify.sql` y `lib/verify.mjs`: regla "un reporte por incidencia con el mismo id y autor";
  - versión del script a `3`;
  - `CHANGELOG.md`.
- **Tests:**
  - `VolumeDataIntegrationTest` en verde, con la regla nueva;
  - `node --test scripts/volume-data/lib/*.test.mjs scripts/volume-data/*.test.mjs`.
- **Verificar:** `./mvnw -B verify` (criterio 2: los tests actuales y `OpenApiContractTest` siguen en verde sin cambios).
- [x] Hecho.
  - `20-incidents.sql` crea los reportes, `90-dataset-info.sql` los cuenta, `verify.sql` añade la regla 8 y la versión del script pasa a `3` (README).
  - `VolumeDataIntegrationTest` falló antes del cambio: 8 reglas, versión `3` y un caso nuevo con un reporte estropeado. Ahora está en verde (32 tests), y Node también (94).
  - Las consultas C5 de adjuntos y comentarios leen ahora `report_id`. Su SQL capturado está regenerado: solo cambia la proyección, sin cambios en filtros ni parámetros.
  - CHANGELOG: entrada en `[Unreleased]` → Added.
  - `./mvnw -B verify`: 2533 tests, 0 fallos, 0 errores, 0 omitidos.

## PR 2 · Unir, separar y acceso por reporte

### 6. Absorbidas fuera de bandeja, mapa y candidatos

- **Ficheros:**
  - `V<ts>__incidents_add_merge_and_operations.sql`: `incidents.merged_into_id` e `incident_operations`;
  - `merged_into_id is null` en `findStaffCandidates*`, `findMapCandidates` y `findOpenInBoundingBox`;
  - SQL capturado regenerado (`IncidentQuerySqlCaptureTest -DupdateSnapshot=true`), revisando el diff, y `scripts/volume-data/lib/queries.mjs` si cambian los parámetros.
- **Tests:**
  - una absorbida no sale en `IncidentMapQueryIntegrationTest` (mapa y `findOpenWithinDistance`, la que usa la detección de duplicados de P4) ni en `IncidentInboxSearchIntegrationTest` (bandeja);
  - `IncidentQueryIndexesIntegrationTest` en verde: mismos resultados y el mismo plan `custom`.
- **Verificar:** `./mvnw -Dtest='IncidentQuerySqlCaptureTest,IncidentQueryIndexesIntegrationTest,IncidentMapQueryIntegrationTest,IncidentInboxSearchIntegrationTest' test`
- [x] Hecho. `V202612261400__incidents_add_merge_and_operations.sql` e `Incident.mergedIntoId`. Fallaron antes del filtro `IncidentMapQueryIntegrationTest.findForMap_andOpenWithinDistance_leaveOutAbsorbedIncidents` e `IncidentInboxSearchIntegrationTest.searchForStaff_inEveryOrder_leavesOutAbsorbedIncidents`. SQL capturado de C1 a C4 regenerado: solo añade la columna y el filtro, sin cambiar parámetros. 127 tests en verde, también migraciones, índices y datos de volumen.

### 7. `IncidentService.merge` (criterios 4 a 8)

- **Ficheros:**
  - `IncidentService.merge`;
  - `IncidentMergeResult`, `IncidentsMerged` e `IncidentNotMergeableException` en el paquete raíz;
  - la idempotencia en `incident_operations`;
  - el bloqueo de las dos filas en orden de id con `lockForUpdate`.
  - Mueve el reporte de la absorbida y sus aportes, repunta las que apuntaban a ella y publica el evento y `INCIDENT_MERGED`.
- **Test:** `IncidentMergeIntegrationTest`:
  - unión correcta;
  - absorbida asignada y superviviente final → 409;
  - misma clave y mismo cuerpo → mismo resultado sin eventos nuevos; otro cuerpo → 409;
  - carrera con `changeStatus(ASSIGNED)` en otro hilo;
  - repunte sin cadenas;
  - `idOf(uuid)` de la absorbida.
- **Verificar:** `./mvnw -Dtest=IncidentMergeIntegrationTest test`
- [x] Hecho.
  - La regla está en `Incident.absorb`; `changeStatus` y `changePriority` responden 404 en una absorbida, así que una asignación que esperaba el bloqueo no la asigna.
  - La idempotencia está en `IncidentOperations`, con un bloqueo consultivo para responder `IDEMPOTENCY_KEY_IN_PROGRESS` (ADR-0026).
  - Al unir se mueven el reporte y sus aportes; lo que el personal aportó en la absorbida se queda con su id.
  - `IncidentServiceTest` e `IncidentMapFacadeTest` pasan los colaboradores nuevos al constructor, sin cambiar aserciones.
  - 101 tests en verde (`IncidentMergeIntegrationTest`, 20), también los de bloqueo y `ModularityTests`.

### 8. `POST /incidents/{id}:split` (criterios 9 y 10)

- **Ficheros:**
  - `web/IncidentController`, `SplitIncidentRequest`, `IncidentSplitResponse`, `IncidentReportSplit`, `IncidentNotSplittableException` y `ReportNotFoundException`;
  - `IncidentService.split` con `requireAnyRole(OPERATOR)`;
  - `Idempotency-Key` obligatoria;
  - `INCIDENT_SPLIT`.
- **Tests:**
  - `IncidentSplitIntegrationTest`: nueva en `REPORTED`, sin técnico y con UUID nuevo; aportes movidos; el origen conserva el resto; único reporte, estado final o reporte ajeno → 409/404; idempotencia;
  - test web: 400 sin clave, 401, 403 para otros roles y 422.
- **Verificar:** `./mvnw -Dtest='IncidentSplitIntegrationTest,IncidentControllerTest' test`, y regenerar `OpenApiContractTest -DupdateSnapshot=true`.
- [x] Hecho. `IncidentService.split`, `Incident.splitFrom` y `POST /incidents/{id}:split`. La incidencia nueva toma los datos de referencia y la fecha del reporte separado y no publica `IncidentCreated`. `IncidentSplitIntegrationTest` e `IncidentControllerTest`, 49 tests en verde; contrato regenerado.

### 9. Acceso del ciudadano por reporte (criterios 11, 13 y 14)

- **Ficheros:**
  - `IncidentService.checkAccess`:
    - para `CITIZEN` y `AUDITOR`, el id es el reporte: 404 si no es suyo;
    - el personal sigue por incidencia (008 y 011, sin tocar la rama del técnico);
  - `CommentService` y `AttachmentService`: el ciudadano lista y descarga solo lo de su reporte más lo del personal (`report_id` nulo) de su incidencia vigente;
  - `IncidentResponse` gana `reportCount`.
- **Test:** `CitizenReportAccessIntegrationTest`, con la secuencia Ana y Luis del DD-004, §7.3:
  - después de unir, cada uno ve lo suyo y lo del personal;
  - la foto del otro da 404 `ATTACHMENT_NOT_FOUND`;
  - igual después de separar.

  Los tests de las specs 008, 011 y 017 siguen sin cambios.
- **Verificar:** `./mvnw -Dtest='CitizenReportAccessIntegrationTest,IncidentServiceTest,CommentIntegrationTest,AttachmentIntegrationTest,IncidentListIntegrationTest' test`
- [x] Hecho

### 10. «Mis incidencias» desde `reports` (criterio 12)

- **Ficheros:** `IncidentRepository` y `findMine*`. Una fila por reporte propio, con el estado de su incidencia vigente, con el mismo cursor y los mismos filtros.
- **Test:** `IncidentListIntegrationTest.findMine_afterMerge_returnsOneRowPerOwnReport`. Los tests de las specs 004 y 012 siguen en verde.
- **Verificar:** `./mvnw -Dtest='IncidentListIntegrationTest,CitizenReportCursorTest' test`
- [x] Hecho

### 11. `reporterIdsOf`, `reportsOf` y `currentIncidentIdOf` (criterios 15 a 17)

- **Ficheros:** `IncidentService` y el record público `IncidentReport` (paquete raíz). Sin rol en `reporterIdsOf` ni en `reportsOf`, para que sirvan desde un listener.
- **Test:** `IncidentServiceTest` y `IncidentMergeIntegrationTest`:
  - reportantes distintos después de unir;
  - `reportsOf` devuelve un par `(reporterId, reportId)` por reporte vigente, también con dos reportes del mismo ciudadano, y sin usuario actual;
  - incidencia inexistente;
  - resolución para el ciudadano y para el personal.
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,IncidentMergeIntegrationTest' test`
- [x] Hecho

### 12. `GET /incidents/{id}/reports` (criterio 18)

- **Ficheros:**
  - `web/IncidentController`, con `pageSize` de 1 a 100 (20 por defecto) y `pageToken`;
  - `IncidentReportResponse` en el paquete raíz;
  - `IncidentService.findReports`: `requireAnyRole(OPERATOR, TECHNICIAN, ADMIN)` y después `checkAccess`, el mismo acceso que el detalle;
  - `ReportRepository`: los reportes de una incidencia por `(created_at desc, id desc)`, con `CursorPage` y `PageCursor`. Sirve el índice `(incident_id)`: una incidencia tiene pocos reportes.
- **Tests:**
  - `IncidentReportsIntegrationTest`: dos reportes después de unir, uno en cada incidencia después de separar, paginación con `pageSize=1` y con el mismo `createdAt`, técnico dentro y fuera de su ámbito (200 y 404) y absorbida (404);
  - test web: 400 con un `pageToken` no válido, 401, 403 para `CITIZEN` (también el reportante) y `AUDITOR`, y 422 con `pageSize` fuera de rango.
- **Verificar:** `./mvnw -Dtest='IncidentReportsIntegrationTest,IncidentControllerTest,PaginationContractTest' test`, y regenerar `OpenApiContractTest -DupdateSnapshot=true`.
- [x] Hecho

### 13. Cierre de la PR 2

- **Ficheros:**
  - `CHANGELOG.md`;
  - `docs/api/openapi.json`;
  - `workspace.dsl`: quitar el tag `Futuro` de la relación `search → incidents` cuando entre la PR de Javi;
  - la spec pasa a `implementada`.
- **Verificar:**
  - `./mvnw -B verify`;
  - `spec-verifier` con la ruta de la spec;
  - `/code-review` sobre el diff.
- [x] Hecho (`workspace.dsl`, con la PR de `:merge`)

## Verificación final

- [ ] `./mvnw -B verify` en verde, en cada PR.
- [ ] Cada criterio de aceptación tiene su test:
  - criterio 1 → `DatabaseMigrationTest`;
  - criterios 2 y 3 → `IncidentApiIntegrationTest` e `IncidentServiceTest`;
  - criterios 4 a 8 → `IncidentMergeIntegrationTest`;
  - criterios 9 y 10 → `IncidentSplitIntegrationTest`;
  - criterios 11, 13 y 14 → `CitizenReportAccessIntegrationTest`;
  - criterio 12 → `IncidentListIntegrationTest`;
  - criterios 15 a 17 → `IncidentServiceTest`;
  - criterio 18 → `IncidentReportsIntegrationTest` e `IncidentControllerTest`.
- [ ] `docs/api/openapi.json` regenerado (PR 2).
- [ ] `ModularityTests` en verde: `incidents` no depende de `search`.

## ¿Qué haría fallar esto?

- **Un adjunto o comentario del reportante queda sin `report_id`,** y tras unir ningún ciudadano lo ve. Lo detectan el test de migración (paso 1) y los del paso 4.
- **Una absorbida sigue en la bandeja o el mapa.** Lo detectan los tests del paso 6.
- **Absorber una incidencia recién asignada.** Lo detecta la carrera del paso 7.
- **Un ciudadano ve la foto o el comentario de otro reporte.** Lo detecta el paso 9.
- **La lista de reportes llega a un ciudadano o a un técnico sin acceso.** Lo detectan los tests del paso 12.
- **Cambiar el significado del id rompe `:confirm` y `:reopen` de P3.** Se detecta con `currentIncidentIdOf` (paso 11) y con los tests de `lifecycle` en `verify`.

## Riesgos y notas

- **Dependencias de la PR 2:**
  - #346 (ya en develop) y el ADR-0029 aceptado: sin bloqueos;
  - lo que viene después, de otros dueños y fuera de esta spec: P3 (avisos con `reportsOf`, confirmar, reabrir y el historial con `currentIncidentIdOf`) y P4 (`:merge` desde el candidato, candidatos obsoletos y panel). Los dos esperan a que la fachada de esta PR esté en develop.
- **Datos de volumen:** el paso 5 cambia la huella de los datos. Las plantillas se vuelven a generar.
- **Datos existentes:** los candidatos `CONFIRMED` que ya hay no se unen solos (DD-004, §9).
