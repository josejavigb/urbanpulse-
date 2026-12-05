# Plan · 014 · Índices de las consultas de incidencias

Spec: [spec.md](spec.md) · [Issue #195](https://github.com/josejavigb/urbanpulse-/issues/195)

La spec está aprobada (2026-12-04). Este plan no cambia su alcance. Los comandos son para Windows, desde la raíz del repositorio. Los pasos 1 y 2 no tocan producción; los pasos 4 y 5 dependen de lo que midan el 3 y el 4: los índices y las decisiones 2 y 3 **solo entran si el dato los justifica**.

## Punto de partida

- `incidents` tiene un solo índice, `incidents_reporter_created_idx (reporter_id, created_at desc, id desc)` (`V202610251239__incidents_add_reporter_created_index.sql`). `attachments` y `comments` ya tienen el suyo `(incident_id, created_at desc, id desc)`: C5 solo se comprueba.
- C1 (`findStaffCandidates`) y C2 (`findMapCandidates`) son `@Query` JPQL con filtros opcionales `(:hasX = false or ...)` y `order by case ... end, created_at, id`. C4 (`findCitizenReports`) ya usa `Specification` y solo envía los filtros presentes. C3 (`findOpenInBoundingBox`) es una `@Query` con caja, ventana y estados abiertos.
- C3 se llama por `search.DuplicateDetectionService.processIncidentCreated` → `IncidentService.findOpenWithinDistance` → `IncidentRepository.findOpenInBoundingBox`, con radio de 100 m (`RADIUS_METERS`) y ventana de 30 días (`WINDOW_DAYS`).
- Ya hay un precedente para capturar el SQL de Hibernate: `IncidentMapQueryIntegrationTest.SqlCapture`, un `StatementInspector` registrado con `spring.jpa.properties.hibernate.session_factory.statement_inspector`.
- `scripts/volume-data` ya tiene: `volume.mjs` (`generate`, `restore`, `verify`), `lib/psql.mjs` (`createPsql(config).run(database, sql, { variables, tuplesOnly })`, por `docker compose exec`), `lib/restore.mjs` (`restore(size, context)`, que se niega si la plantilla no está verificada), `lib/args.mjs` (`readConfig`, `templateName`) y los tests `*.test.mjs`. `restore` copia `urbanpulse_ref_<N>` en `urbanpulse_bench`.
- **La plantilla se genera con el esquema de ese momento.** Una plantilla `urbanpulse_ref_<N>` ya generada no tiene los índices nuevos: para medir el "después" se aplica el fichero de la migración sobre la base restaurada (paso 6), sin regenerar. Regenerar el millón son 20 minutos.
- `VolumeDataIntegrationTest` tiene métodos estáticos de paquete reutilizables (`POSTGRES`, `generate(database, size, seed)`, `jdbcFor`, `jdbcUrl`), con 1.000 incidencias de semilla 42.
- Migraciones recientes: `V202612031200` (PR #280), `V202612041800` (PR #284) y `V202612051000` (PR #282). La nueva es `V202612051200__incidents_add_query_indexes.sql`.

## Pasos

### 1. Captura del SQL de Hibernate de C1 a C5 (decisión 1)

- Ficheros:
  - `src/test/java/com/urbanpulse/backend/incidents/IncidentQuerySqlCaptureTest.java` (nuevo).
  - `scripts/volume-data/sql/explain/c1-staff-candidates.sql`, `c2-map-candidates.sql`, `c3-open-in-bounding-box.sql`, `c4-citizen-reports-*.sql` (uno por forma: con y sin estado y categoría, y los dos órdenes; primera página y página con cursor) y `c5-attachments.sql` y `c5-comments.sql` (nuevos).
- Cambio: el test arranca con `TestcontainersConfiguration` y un `StatementInspector` propio (como `IncidentMapQueryIntegrationTest.SqlCapture`), llama a cada método del repositorio con parámetros representativos de la spec y guarda el SQL real con `?` convertidos en `$1`, `$2`... (sin tocar literales). Los ficheros se comparan con lo capturado: si Hibernate genera otro SQL, el test falla y se regenera con `-DupdateSnapshot=true`, como `OpenApiContractTest`. Así los ficheros del script no se quedan desfasados. Los tipos y valores de los parámetros no van en el `.sql`: los fija el paso 2 (`lib/queries.mjs`).
- Test que lo demuestra: criterio 3 (parte previa: el SQL analizado es el real) y supuesto `[CONFIRMADO]` de la forma de C1 y C2. `IncidentQuerySqlCaptureTest.capture_staffAndMapQueries_matchFilesOfTheScript` (y uno por consulta).
- Verificar: `.\mvnw.cmd -Dtest=IncidentQuerySqlCaptureTest test` y, para generar los ficheros la primera vez, `.\mvnw.cmd -Dtest=IncidentQuerySqlCaptureTest -DupdateSnapshot=true test`.
- Modelo: Sonnet high.
- [x] Hecho

### 2. `explain.mjs` y sus tests

- Ficheros: `scripts/volume-data/explain.mjs`, `scripts/volume-data/lib/queries.mjs` (catálogo C1 a C5: fichero SQL, tipos y valores de los parámetros), `scripts/volume-data/lib/explain.mjs` (ejecutar, medir y resumir), `scripts/volume-data/lib/explain.test.mjs` y `scripts/volume-data/lib/queries.test.mjs`; sección nueva en `scripts/volume-data/README.md`.
- Cambio:
  - `node scripts\volume-data\explain.mjs --size <N> --phase antes|despues`: restaura `<N>` con `restore` (que se niega si la plantilla no está verificada, y sale con 1: criterio 1), ejecuta `analyze incidents` y, para cada consulta, `PREPARE` + 3 `EXECUTE` con `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)`, descartando la primera (caché caliente).
  - Con `--phase despues`, aplica antes el fichero `V202612051200__incidents_add_query_indexes.sql` con `psql` y anota lo que tarda. Con `--phase antes`, no.
  - C1 y C2 se ejecutan además con `plan_cache_mode = force_generic_plan`, para comprobar el supuesto `[INFERIDO]` del plan genérico (decisión 3).
  - Guarda en `docs/specs/incidents/014-indices-de-consultas/resultados/<tamaño>-<fase>.json` el plan, el tiempo de planificación y ejecución, las filas y los buffers, y en `<tamaño>-<fase>.md` la mediana, el nodo principal (`Seq Scan`, `Index Scan`, `Bitmap Heap Scan`) y si hay `Sort` aparte. Cabecera con la versión del script, la semilla, el tamaño, el equipo, la versión de PostgreSQL y su configuración (`shared_buffers`, `work_mem`, `random_page_cost`).
  - Escrituras: con `--writes`, `EXPLAIN (ANALYZE)` de un `insert ... select` de 10.000 filas copiadas de `incidents` dentro de una transacción que termina en `rollback`, y el tamaño de cada índice (`pg_relation_size`). Se añade a la misma salida.
  - Código de salida: 0 bien, 1 si la base no está verificada o falla PostgreSQL, 2 con parámetros no válidos (igual que `volume.mjs`).
- Test que lo demuestra: criterio 1.
  - `explain.test.mjs`: `main` con `psql` simulado devuelve 1 si `restore` se niega (base sin verificar); devuelve 2 con parámetros no válidos; ejecuta 3 veces y descarta la primera; la mediana y el nodo principal salen del JSON del plan; dos ejecuciones con las mismas respuestas producen el mismo resumen (reproducible).
  - `queries.test.mjs`: cada fichero `sql/explain/*.sql` existe y su número de `$n` coincide con el de parámetros del catálogo.
- Verificar: `node --test 'scripts/volume-data/**/*.test.mjs'`
- Modelo: Sonnet high.
- [ ] Hecho

### 3. Línea base (antes de la migración)

- Ficheros: `docs/specs/incidents/014-indices-de-consultas/resultados/<tamaño>-antes.json` y `.md`.
- Comandos (con `docker compose up -d` y Docker Desktop en marcha; la base de las mediciones es `urbanpulse_bench`, nunca `urbanpulse`). Por cada tamaño que admita la máquina:

  ```powershell
  node scripts\volume-data\volume.mjs generate --size 10000
  node scripts\volume-data\explain.mjs --size 10000 --phase antes --writes
  node scripts\volume-data\volume.mjs generate --size 100000
  node scripts\volume-data\explain.mjs --size 100000 --phase antes --writes
  node scripts\volume-data\volume.mjs generate --size 1000000
  node scripts\volume-data\explain.mjs --size 1000000 --phase antes --writes
  ```

  Orden de los tamaños: 1.000 (si se quiere la curva completa), 10.000 y 100.000 siempre; 1.000.000 si caben 4,3 GB de plantilla más otros 4,3 GB de la base de trabajo y unos 20 minutos de `generate` (README de `volume-data`, "Tiempos"). `generate` solo se repite si la plantilla no existe: las mediciones del "después" reutilizan la misma. Si el millón no cabe, se anota el mayor tamaño medido y se registra en la deuda.
- Test que lo demuestra: criterio 2 (resultados de C1 a C5 en todos los tamaños que admita la máquina, con la mediana de tres ejecuciones). Se comprueba a mano: un `.md` por tamaño con las cinco consultas, y repetir `explain.mjs --size 10000 --phase antes` da el mismo plan (criterio 1).
- Verificar: `Get-ChildItem docs\specs\incidents\014-indices-de-consultas\resultados`
- Modelo: Sonnet low (ejecutar y guardar), Sonnet medium para anotar el equipo.
- [ ] Hecho

### 4. Decisión basada en datos

- Ficheros: `docs/specs/incidents/014-indices-de-consultas/resultados/decision.md` (nuevo).
- Cambio: para cada candidato de la spec, una fila con el plan de la línea base en 100.000 o más, y si cumple el criterio 4: el plan pasa de recorrer la tabla (`Seq Scan`) a usar el índice, o la mediana baja al menos un 50 %. El criterio se comprueba **de verdad en el paso 6**; aquí se decide qué se prueba. Se deciden además:
  - **Decisión 2** (`priority_rank`): solo si la línea base de C1 y C2 muestra un `Sort` caro en 100.000 o más y el índice `(status, created_at, id)` no lo quita. Si no, se descarta y se documenta con su plan.
  - **Decisión 3** (`Specification`): solo si la ejecución con `force_generic_plan` muestra que el plan genérico no usa los índices y el personalizado sí. Si C1 y C2 ya usan bien los índices, se descarta.
  - `(reporter_id, status, created_at desc, id desc)` para C4: solo si el filtro por estado de un ciudadano con muchos reportes no se resuelve con el índice actual.
- Test que lo demuestra: criterio 4 (la justificación de cada índice o su descarte con el plan). Revisión humana de Fernando antes de seguir: **para** y espera su visto bueno si algún candidato exige cambiar `Incident` o las consultas de P4.
- Verificar: revisión de `decision.md` (sin comando).
- Modelo: Sonnet medium.
- [ ] Hecho

### 5. Migración, mapeo y reescritura (solo lo decidido en el paso 4)

- Ficheros:
  - `src/main/resources/db/migration/V202612051200__incidents_add_query_indexes.sql`: los índices aprobados, y si aplica la decisión 2, `alter table incidents add column priority_rank smallint generated always as (case priority when 'URGENT' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2 when 'LOW' then 3 else 4 end) stored` con el índice que la usa. El `CASE` es el mismo que el de las consultas.
  - Si aplica la decisión 2: `incidents/domain/Incident.java` (campo `priorityRank` con `@Column(name = "priority_rank", insertable = false, updatable = false)`, sin setter) y el `ORDER BY` de C1 y C2 en `IncidentRepository.java`. El filtro del cursor de C1 (`afterPriorityRank`) también pasa a la columna.
  - Si aplica la decisión 3: `IncidentRepository.java` (C1 y C2 pasan a `Specification`, como `findCitizenReports`, con los mismos parámetros y el mismo orden). No se toca ningún fichero de `search`: los contratos de `IncidentService` y de los criterios no cambian.
  - `src/test/java/com/urbanpulse/backend/incidents/IncidentQueryIndexesIntegrationTest.java` (nuevo) y `src/test/resources/incidents/query-results-baseline.json` (nuevo, se genera **antes** de cambiar producción).
- Cambio y orden de trabajo:
  1. Escribir `IncidentQueryIndexesIntegrationTest` y generar `query-results-baseline.json` con el código actual (sin migración nueva ni reescritura): los ids, en orden, de C1 a C5 sobre las 1.000 incidencias de `incidents/010` (semilla 42). Reutiliza `VolumeDataIntegrationTest.POSTGRES` y `generate(...)`, que son de paquete: si compartir el contenedor da problemas, se extrae `generate` y `psql` a una clase auxiliar sin cambiar el test existente.
  2. Con esa base verde, añadir la migración y, si procede, el mapeo y la reescritura.
  3. Dejar anotado en la migración, como comentario SQL, el coste en escrituras que midió el paso 6.
- Test que lo demuestra: criterio 3 y criterio 5.
  - `IncidentQueryIndexesIntegrationTest.queries_afterMigration_returnSameRowsInSameOrderAsBaseline` (C1 con y sin filtros y con cursor, C2 con la caja del centro y de toda la ciudad, C3, C4 con los dos órdenes y página profunda, C5).
  - `IncidentQueryIndexesIntegrationTest.migration_createsOnlyTheApprovedIndexes` (consulta `pg_indexes`) y, si aplica, `priorityRank_isGeneratedAndNotWritten` (insertar y cambiar la prioridad deja el rango coherente y Hibernate no lo escribe).
  - Una incidencia que cambia de prioridad (`Incident.changePriority`) y se vuelve a leer, para comprobar que la columna generada la sigue.
  - `ModularityTests` y `OpenApiContractTest` sin cambios.
- Verificar: `.\mvnw.cmd -Dtest='IncidentQueryIndexesIntegrationTest,IncidentQuerySqlCaptureTest,VolumeDataIntegrationTest,IncidentInboxSearchIntegrationTest,IncidentMapQueryIntegrationTest,ModularityTests,OpenApiContractTest' test`
- Modelo: Sonnet high.
- [ ] Hecho

### 6. Medición después y resultados

- Ficheros: `docs/specs/incidents/014-indices-de-consultas/resultados/<tamaño>-despues.json` y `.md`, y `resultados/README.md` con la tabla antes y después de cada índice y su coste en escrituras (tiempo del lote de 10.000 inserciones y tamaño en disco de cada índice).
- Comandos (mismas plantillas que el paso 3, sin regenerar):

  ```powershell
  node scripts\volume-data\explain.mjs --size 10000 --phase despues --writes
  node scripts\volume-data\explain.mjs --size 100000 --phase despues --writes
  node scripts\volume-data\explain.mjs --size 1000000 --phase despues --writes
  ```

- Cambio: por cada índice de la migración, comprobar el criterio 4 en el tamaño de 100.000 o más; si alguno no lo cumple, **sale de la migración** (y se vuelve a ejecutar el paso 5) y se documenta como descartado con su plan. Un candidato descartado por el coste en escrituras va a la deuda con la condición para retomarlo.
- Test que lo demuestra: criterio 4 y criterio 2 (resultados "antes" y "después" en los mismos tamaños).
- Verificar: `node scripts\volume-data\volume.mjs verify` sobre la base restaurada (la carga sigue funcionando: criterio 5) y `Get-ChildItem docs\specs\incidents\014-indices-de-consultas\resultados`.
- Modelo: Sonnet low (ejecutar), Sonnet medium (tabla y descartes).
- [ ] Hecho

### 7. Cierre y entrega

- Ficheros:
  - `CHANGELOG.md` (en `[Unreleased]`: **Added** con los índices y, si aplican, la columna `priority_rank` y la reescritura de C1 y C2; spec `incidents/014`, issue #195) y `docs/specs/incidents/014-indices-de-consultas/spec.md` (`estado: implementada`; sección "Entrega a José", criterio 6).
  - `docs/specs/incidents/deuda-tecnica.md`: `D-25` (la validación de los índices con carga k6 queda pendiente de #237, kit común de Nacho; la rama `feature/incident-attachment-storage` ya usa hasta `D-24`, así que si al integrar hay otra entrada con ese ID se renumera) y, si procede, una entrada por candidato descartado o por tamaño que no cupo.
  - Este plan con la evidencia.
- Entrega a José (criterio 6), como nota en la PR y en la spec: la migración `V202612051200__incidents_add_query_indexes.sql`; las plantillas `urbanpulse_ref_100000` y `urbanpulse_ref_1000000` con `volume.mjs restore`; el orden (restaurar, medir el "antes" con la etiqueta de la etapa 2 sin la migración, aplicar la migración, medir el "después"); y la salida de `explain.mjs`. La etiqueta de la etapa 2 la fija José (no existe todavía en el repositorio): se anota la que elija.
- Verificación:
  - `.\mvnw.cmd -B verify`
  - `node --test 'scripts/volume-data/**/*.test.mjs'`
  - Subagente `spec-verifier` con la ruta de la spec, y después `/code-review` sobre el diff.
- PR (el equipo decide cuándo): título `feat(incidents): add query indexes` o el tipo que corresponda, `Refs #195`, aviso de que k6 queda para #237 y petición de revisión a @Javier-Hernando si cambian C1 o C2.
- Modelo: Sonnet medium para CHANGELOG, deuda, spec y plan; Sonnet low para ejecutar los comandos.
- [ ] Hecho

## Cambios en otros bloques

| Bloque | Qué | Revisa |
|---|---|---|
| P4 `search` | Ningún fichero de `search`. Solo si se aplica la decisión 3 (y la 2), cambia por dentro `IncidentRepository.findStaffCandidates` y `findMapCandidates`, que usan las pantallas de P4 (`GET /api/v1/search/incidents` y `map-incidents`). Mismos parámetros, mismo resultado, mismo orden | @Javier-Hernando |
| José (#237) | Recibe la migración y las condiciones para medir con k6 (paso 7) | @josejavigb |

## Trazabilidad de criterios

| Criterio | Paso | Test o evidencia |
|---|---|---|
| 1. Reproducible | 2 y 3 | `explain.test.mjs` (código de salida y reproducibilidad); `IncidentQuerySqlCaptureTest` (SQL real); dos ejecuciones de `explain.mjs` con el mismo plan |
| 2. Línea base | 3 y 6 | `resultados/<tamaño>-antes.*` y `-despues.*` en todos los tamaños que admita la máquina |
| 3. Mismos resultados | 5 | `IncidentQueryIndexesIntegrationTest.queries_afterMigration_returnSameRowsInSameOrderAsBaseline` |
| 4. Cada índice se justifica | 4 y 6 | `resultados/decision.md` y `resultados/README.md` (plan o mediana, y coste en escrituras); descartados con su plan |
| 5. Migración | 5 y 7 | `V202612051200__incidents_add_query_indexes.sql`; `.\mvnw.cmd -B verify` (incluye `ModularityTests`, `OpenApiContractTest`, `VolumeDataIntegrationTest`); `volume.mjs generate` y `verify` |
| 6. Entrega a José | 7 | Sección "Entrega a José" en la spec y nota en la PR |

## Verificación final

- [ ] `.\mvnw.cmd -B verify` en verde (pegar aquí el resumen de la salida)
- [ ] `node --test 'scripts/volume-data/**/*.test.mjs'` en verde
- [ ] Cada criterio de aceptación tiene su evidencia (tabla anterior)
- [ ] `docs/api/openapi.json` sin cambios (`OpenApiContractTest` en verde)
- [ ] `CHANGELOG.md`, `deuda-tecnica.md` (`D-25`) y spec (`estado: implementada`) actualizados
- [ ] `spec-verifier` y `/code-review` sin hallazgos abiertos

## ¿Qué haría fallar esto?

- Los planes de 1.000 y 10.000 filas no usan los índices aunque existan, porque el planificador prefiere el recorrido de la tabla: por eso el criterio 4 se mide en 100.000 o más → se detecta en el paso 4 con la línea base.
- El plan genérico de C1 y C2 ignora los índices por los filtros `(:hasX = false or ...)` → se detecta con la ejecución `force_generic_plan` del paso 2; si se confirma, decisión 3.
- `priority_rank` reescribe la tabla al añadirla y tarda en el millón → se mide en `--phase despues` y se anota en la migración; si es inaceptable, se descarta la decisión 2.
- `ddl-auto: validate` falla si el mapeo de `priority_rank` no coincide con la columna → lo detecta cualquier test `@SpringBootTest` (paso 5).
- Los resultados cambian de orden con el índice nuevo (empates o `null` en la prioridad) → lo detecta `queries_afterMigration_returnSameRowsInSameOrderAsBaseline`, que usa la línea base guardada antes de tocar producción.
- La plantilla ya generada no tiene los índices: medir el "después" sin aplicar la migración daría el mismo plan → `explain.mjs --phase despues` la aplica y lo anota en la salida.
- El SQL del script se desfasa de lo que genera Hibernate → falla `IncidentQuerySqlCaptureTest`.

## Riesgos y notas

- Las mediciones se hacen sobre el esquema de `develop`, sin la columna `uuid` de la PR #284 (no fusionada): una columna sin índice no cambia los planes de C1 a C5.
- Las mediciones k6 (#237, José y el kit común de Nacho) no bloquean esta PR: quedan como `D-25` y se avisa en la PR.
- Los tiempos dependen del equipo y de Docker Desktop: se guarda la configuración con cada resultado y se compara solo dentro de la misma máquina.
- Un índice parcial sobre `status` depende de la lista de estados cerrados (`RESOLVED`, `CLOSED`, `REJECTED`): si el ciclo de vida cambia, hay que revisar `findOpenInBoundingBox` y el índice a la vez.
- Si el millón no cabe en la máquina, se mide hasta donde llegue y se registra en la deuda con el tamaño que permitiría retomarlo.
