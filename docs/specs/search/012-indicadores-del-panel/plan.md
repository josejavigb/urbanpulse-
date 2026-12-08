# Plan · search/012 · Indicadores del panel de operación

Spec: [spec.md](spec.md) · Issue: #245

Requisito previo: `categoryId` en `IncidentCreated` (Q-1, Fernando) antes del paso 2. #289 y #303 ya están integradas.

## Pasos

### 1. Tabla `incident_facts`

- Ficheros: `V<fecha>__search_create_incident_facts.sql` (`incident_facts` e `incident_fact_districts`), `search/domain/IncidentFact.java`, `IncidentFactRepository.java`.
- Test: `IncidentFactRepositoryIntegrationTest` (Testcontainers): las actualizaciones condicionales por dato (`status_at`, `priority_at`, `department_at`, `district_at`) solo escriben si el instante es posterior, y un conjunto de distritos más nuevo sustituye entero al anterior (0, 1 y 2 distritos).
- Verificar: `./mvnw -Dtest=IncidentFactRepositoryIntegrationTest test`.

### 2. Proyector

- Ficheros: `search/IncidentFactsProjector.java`, con un `@ApplicationModuleListener` por evento.
- Tests: `IncidentFactsProjectorTest` (criterios 14 a 17) e `IncidentFactsProjectorIntegrationTest` (eventos repetidos, desordenados y antes de `IncidentCreated`).
- Verificar: `./mvnw -Dtest='IncidentFactsProjector*' test`.

### 3. Relleno inicial

- Ficheros: `search/IncidentFactsBackfill.java`: páginas de 100 con `searchForStaff` en orden `OLDEST`, páginas de `resolutionDates`, y para cada página los distritos con `listDistricts` y `filterIncidentIdsByDistrict` en sublotes de como mucho 101 ids. Arranque si la tabla está vacía.
- Tests: `IncidentFactsBackfillIntegrationTest` (criterios de relleno) y `IncidentFactsBackfillTest`: con más de 101 incidencias, registra el tamaño de cada llamada a `filterIncidentIdsByDistrict` (ninguna pasa de 101) y comprueba que ninguna incidencia se queda sin procesar; una incidencia en dos distritos queda en los dos; un cambio de prioridad a mitad del relleno no la saca del recorrido.
- Verificar: `./mvnw -Dtest=IncidentFactsBackfillIntegrationTest test`.

### 4. Endpoint de indicadores

- Ficheros: `search/IndicatorsService.java` (ámbito, filtros y agregados en SQL), `search/web/IndicatorsController.java`, `IndicatorsQuery` y los `record` de la respuesta; `docs/api/openapi.json` regenerado.
- Tests: `IndicatorsServiceTest` (ámbito del técnico), `IndicatorsControllerTest` (401, 403 y 422), `IndicatorsIntegrationTest` (recuentos que cuadran, incluida una incidencia en dos distritos que cuenta una vez en los totales y en los dos grupos de `byDistrict`, y RQ-07 con dos técnicos y una reasignación con el evento retrasado).
- Verificar: `./mvnw -Dtest='Indicators*,OpenApiContractTest,ModularityTests' test`.

### 5. Documentación

- `docs/specs/search/deuda-tecnica.md` (D-S3) y `CHANGELOG.md`.

## Verificación final

- [ ] `./mvnw -B verify` en verde (CI)
- [ ] Cada criterio con su test
- [ ] `ModularityTests`: `search` solo usa lo que permiten ADR-0015 y ADR-0019

## ¿Qué haría fallar esto?

- Tomar el permiso del técnico de `department_id` de la tabla → lo detecta el criterio 12 con el evento retrasado.
- Un evento viejo que pisa uno nuevo → criterio 16.
- Agregar en memoria → revisión del código y experimento 4 (RQ-02).

## Riesgos y notas

- R-4 del DD-006: la lista de ids del técnico (D-L8) se mide en el experimento 4.
