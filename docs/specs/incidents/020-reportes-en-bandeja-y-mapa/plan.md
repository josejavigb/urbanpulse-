# Plan · 020 · Número de reportes en la bandeja y en el mapa

Spec: [spec.md](spec.md) · Issues: #197 y #390

## Ficheros de otro bloque

`search` es de Javi, que revisa esta parte:

- **Código** (`src/main/java/com/urbanpulse/backend/search/`): `StaffIncidentSummary`, `IncidentMapPoint`, `StaffIncidentInboxService` e `IncidentMapService`.
- **Tests** (`src/test/java/com/urbanpulse/backend/search/`): `StaffIncidentInboxServiceTest`, `StaffIncidentInboxIntegrationTest`, `IncidentMapServiceTest`, `IncidentMapOpenApiContractTest`, `web/IncidentMapControllerTest` y `web/StaffIncidentInboxControllerTest`.
- **Frontend, solo datos de prueba** (`frontend/src/features/search/`): `inbox/InboxPage.test.tsx` y `map/MapPage.test.tsx`.
- **Specs:** una nota en `search/007` y otra en `search/008`, cuyo criterio 9 habla de «exactamente los nueve campos».

`IncidentFactsBackfill` y sus tests no se tocan.

## Pasos

### 1. Contar en `incidents`

- Ficheros:
  - `domain/ReportRepository.java`: consulta `select r.incidentId, count(r) … where r.incidentId in :ids group by r.incidentId`.
  - `IncidentService.java`: `reportCountsOf`, que con una lista vacía no consulta; y `findForMap`, que rellena el recuento en sus dos salidas (personal y técnico) después de aplicar el límite.
  - `IncidentMapCandidate.java`: `reportCount`. Conserva un constructor con los nueve campos de hoy, el que usa la consulta JPQL, así que su SQL no cambia.
- Tests:
  - `IncidentReportCountIntegrationTest` (nuevo, Testcontainers): recuento con un reporte, tras unir y tras separar, también en el mapa; una sola consulta agrupada, y ninguna sin ids; y `searchForStaff` sin consultas a `reports` (criterios 1 a 3, 6 y 7).
  - `IncidentMapFacadeTest`: en el mapa del operador y del técnico, un solo recuento y solo con los ids devueltos; ninguno si no hay puntos (criterios 5 y 6).
  - `IncidentMapQueryIntegrationTest`: hoy exige una sola sentencia en el mapa. Pasa a exigir dos, la de siempre y la agrupada. La comprobación sobre la primera no se relaja.
- Verificar: `./mvnw -Dtest='IncidentReportCount*,IncidentMap*,IncidentInboxSearch*,IncidentQuerySqlCaptureTest' test`
- [x] Hecho

### 2. Exponerlo en `search`

- Ficheros: los cuatro de código de `search`; `docs/api/openapi.json`, regenerado; y las notas en `search/007` y `search/008`.
  - `StaffIncidentInboxService` llama una vez a `reportCountsOf` con los ids de la página ya completa.
  - `IncidentMapService` copia el campo del candidato.
- Tests:
  - `StaffIncidentInboxServiceTest`: con dos lotes y filas descartadas, una sola llamada y solo con los ids devueltos (criterio 4); página vacía (criterio 6).
  - `StaffIncidentInboxIntegrationTest`: la bandeja devuelve 2 tras unir (criterio 2).
  - `IncidentMapServiceTest`, los dos tests web e `IncidentMapOpenApiContractTest`: el campo llega a la respuesta y al contrato (criterio 8). `IncidentMapControllerTest` pasa de 9 a 10 campos.
- Verificar:
  - `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`
  - `./mvnw -Dtest='StaffIncidentInbox*,IncidentMap*,IncidentFactsBackfill*,OpenApiContractTest,ModularityTests' test`
- [x] Hecho

### 3. Datos de prueba del frontend

- Ficheros: `InboxPage.test.tsx` y `MapPage.test.tsx`, con `reportCount: 1` en sus datos tipados. Sin él no compila `tsc -b`. Ningún componente cambia.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`
- [x] Hecho

### 4. Cierre

- Crear `changelog.d/197-report-count.md`, sin tocar `CHANGELOG.md`:

      ### Added

      - Número de reportes de cada incidencia en la bandeja y en el mapa del personal (`reportCount`, spec `incidents/020`). La web todavía no lo muestra (#197).

- `spec.md` pasa a `implementada`.
- En la descripción de la PR, avisar de que la entrada va en `changelog.d/` según la propuesta del equipo, y de que se pasa a `CHANGELOG.md` si no se acepta.
- [x] Hecho

## Verificación final

- [x] Suite completa del backend en verde, en tres grupos de clases en paralelo: 3295 tests, 0 fallos, 0 errores, 0 omitidos. Después, `verify` con el último test retocado: BUILD SUCCESS
- [x] Frontend: lint, build y 989 tests en verde
- [x] Cada criterio de aceptación tiene su test:
  - 1 y 3 → `IncidentReportCountIntegrationTest.reportCounts_followMergeAndSplit`
  - 2 → el mismo y `StaffIncidentInboxIntegrationTest.search_mergedIncidents_returnsTheSurvivorWithAllItsReports`
  - 4 → `StaffIncidentInboxServiceTest.search_acrossBatches_countsReportsOnceAndOnlyForThePage` y `IncidentReportCountIntegrationTest.reportCountsOf_severalIncidents_usesOneGroupedQueryAndNoneWithoutIds`
  - 5 → `IncidentMapFacadeTest.findForMap_reportCounts_areAskedOnceAndOnlyForTheReturnedPoints` e `IncidentMapQueryIntegrationTest.findForMap_sql_isOneLimitedProjectionAndOneGroupedReportCount`
  - 6 → `IncidentMapFacadeTest.findForMap_withoutPoints_doesNotCountReports` y, en la bandeja, `StaffIncidentInboxServiceTest.search_stopsAfterMaxBatchesAndContinuesFromTheLastReadIncident`
  - 7 → `IncidentReportCountIntegrationTest.searchForStaff_doesNotReadReports`
  - 8 → `OpenApiContractTest`, `IncidentMapOpenApiContractTest` y los tests web de los dos endpoints
- [x] `docs/api/openapi.json` solo cambia en `StaffIncidentSummary` e `IncidentMapPoint`
- [x] `CHANGELOG.md`, `AGENTS.md`, `CONTRIBUTING.md` y la plantilla de PR, sin cambios

## Qué puede chocar con otras PR

La que entre en segundo lugar trae `develop` y resuelve.

- **#427 (unir desde el candidato, Javi):**
  - `docs/api/openapi.json`: cambia otros esquemas, así que Git puede mezclarlo solo. Aun así se regenera con `OpenApiContractTest`; no se arregla a mano.
  - `search/008/spec.md`: toca el criterio 14 y esta PR el 9. No deberían chocar.
  - Ningún fichero Java en común.
- **#429 (bandeja del técnico, Javi):** es la que más puede chocar. Cambia `StaffIncidentInboxService` justo al lado del `return` que cambia esta PR, además de `StaffIncidentInboxServiceTest`, `StaffIncidentInboxIntegrationTest`, `InboxPage.test.tsx` y `search/007/spec.md`. Se conservan los dos cambios.
- **#401 (panel):** `InboxPage.test.tsx`.

## ¿Qué haría fallar esto?

- Contar en cada lote o por incidencia → lo detectan los tests que miran las llamadas y el SQL (pasos 1 y 2).
- Contar antes de aplicar el ámbito del técnico o el límite → el test del mapa, que comprueba los ids que se cuentan.
- Que el mapa vaya más lento por la consulta añadida → no lo detecta ningún test. Si se repiten los experimentos de carga del mapa, hay que tenerlo en cuenta al comparar con `v0.2.1`.
