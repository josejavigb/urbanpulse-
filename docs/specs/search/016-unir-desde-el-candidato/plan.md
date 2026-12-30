# Plan · 016 · Unir desde el candidato

Spec: [spec.md](spec.md) · Issue: #197

## Pasos

### 1. Estados nuevos del candidato

- Ficheros: migración `V<fecha>__search_duplicate_candidates_merged.sql` (amplía el `CHECK` de `status` y añade `survivor_incident_id`), `domain/CandidateStatus.java`, `domain/DuplicateCandidate.java` (`merge(survivor, motivo)` y `obsolete()`).
- Test: `DuplicateCandidateTest` (transiciones permitidas y no permitidas).
- Verificar: `./mvnw -Dtest=DuplicateCandidateTest test`.

### 2. Endpoint `:merge`

- Ficheros: `DuplicateSearchService.merge`, `MergeCandidateResult`, `CandidateNotMergeableException`, `web/SearchController`, `web/MergeCandidateRequest`, `docs/api/openapi.json`.
- Tests: `DuplicateSearchServiceTest` (criterios 1 a 5), `SearchControllerTest` (criterios 2, 3 y 6), `DuplicateMergeIntegrationTest` con Testcontainers (criterios 1, 4, 5 y 7, de punta a punta con `incidents`).
- Verificar: `./mvnw -Dtest='DuplicateSearch*,SearchController*,DuplicateMerge*,OpenApiContractTest' test`.

### 3. Eventos

- Ficheros: `listener/IncidentMergeListener` (criterio 8 y 9), `listener/IncidentSplitListener` (criterios 10 y 11), `domain/IncidentFactWriter` (`merged` y `split`), `DuplicateDetectionService` (entrada para una incidencia que no viene de `IncidentCreated`).
- Tests: unitarios de los dos listeners y `IncidentMergeAndSplitIntegrationTest` (eventos repetidos sin efectos dobles).
- Verificar: `./mvnw -Dtest='IncidentMerge*,IncidentSplit*' test`.

### 4. Documentación

- Specs `search/006` y `search/008` (los estados nuevos), `CHANGELOG.md` y checklist de #197.

## Verificación final

- [ ] `./mvnw -B verify` en verde (CI), con `ModularityTests` y `OpenApiContractTest`
- [ ] Cada criterio con su test
