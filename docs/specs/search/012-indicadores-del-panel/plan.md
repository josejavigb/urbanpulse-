# Plan · search/012 · Indicadores del panel de operación

Spec: [spec.md](spec.md) · Issue: #245

Requisito previo: #289 (`IncidentPriorityChanged`) y #303 (`resolutionDates`) integradas, y `categoryId` en `IncidentCreated` (Q-1).

## Pasos

### 1. Tabla `incident_facts`

- Ficheros: `V<fecha>__search_create_incident_facts.sql`, `search/domain/IncidentFact.java`, `IncidentFactRepository.java`.
- Test: `IncidentFactRepositoryIntegrationTest` (Testcontainers): las actualizaciones condicionales por dato (`status_at`, `priority_at`, `department_at`, `district_at`) solo escriben si el instante es posterior.
- Verificar: `./mvnw -Dtest=IncidentFactRepositoryIntegrationTest test`.

### 2. Proyector

- Ficheros: `search/IncidentFactsProjector.java`, con un `@ApplicationModuleListener` por evento.
- Tests: `IncidentFactsProjectorTest` (criterios 14 a 17) e `IncidentFactsProjectorIntegrationTest` (eventos repetidos, desordenados y antes de `IncidentCreated`).
- Verificar: `./mvnw -Dtest='IncidentFactsProjector*' test`.

### 3. Relleno inicial

- Ficheros: `search/IncidentFactsBackfill.java` (páginas de `incidents` y `resolutionDates`, distritos por lote con `UrbanContextService`), arranque si la tabla está vacía.
- Tests: `IncidentFactsBackfillIntegrationTest` (criterios 18 y 19).
- Verificar: `./mvnw -Dtest=IncidentFactsBackfillIntegrationTest test`.

### 4. Endpoint de indicadores

- Ficheros: `search/IndicatorsService.java` (ámbito, filtros y agregados en SQL), `search/web/IndicatorsController.java`, `IndicatorsQuery` y los `record` de la respuesta; `docs/api/openapi.json` regenerado.
- Tests: `IndicatorsServiceTest` (ámbito del técnico, criterios 9 a 13), `IndicatorsControllerTest` (401, 403, 422, criterios 7 y 8), `IndicatorsIntegrationTest` (criterios 1 a 6 con datos que cuadran, y RQ-07 con dos técnicos y una reasignación con el evento retrasado).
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
