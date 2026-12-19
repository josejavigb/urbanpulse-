# Plan · search/013 · Retirar el listado de duplicados sin paginar

Spec: [spec.md](spec.md) · Issue: #344

## Pasos

### 1. Quitar el endpoint y su código

- Ficheros: `search/web/SearchController.java` (sin el `GET`), `DuplicateSearchService.java` (sin `getCandidatesForIncident`), `domain/DuplicateCandidateRepository.java` (sin `findByOriginalIncidentId`), `docs/api/openapi.json`.
- Tests: se quitan los que solo probaban lo retirado (`SearchControllerTest.getDuplicates_*`, `DuplicateSearchServiceTest.getCandidatesForIncident_*` y la aserción de `findByOriginalIncidentId` en `DuplicateCandidateRepositoryIntegrationTest`). Los de `:confirm`, `:reject` y el listado paginado siguen igual.
- Verificar: `./mvnw -Dtest='SearchControllerTest,DuplicateSearchServiceTest,DuplicateCandidateRepositoryIntegrationTest,OpenApiContractTest' test`.

### 2. Excepción de paginación

- Si #345 está integrada: quitar `/api/v1/search/duplicates/{incidentId}` de `PaginationRule.EXCEPTIONS` y ejecutar `PaginationContractTest`.

### 3. Documentación

- Nota en la spec `search/005` y `CHANGELOG.md`.
