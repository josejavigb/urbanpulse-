# Plan · 005 · Gestión de candidatos a incidencias duplicadas

Spec: [spec.md](spec.md)

## Pasos

### 1. Alinear modelo y esquema de `search`

- Ficheros: `DuplicateCandidate.java`, nuevo enum y excepción de estado en `search`, `DuplicateCandidateRepository.java`, ajuste de tipos de ID en `DuplicateSearchService.java` y `SearchController.java`, nueva migración `V<yyyyMMddHHmm>__search_create_duplicate_candidates.sql`.
- Test que lo demuestra: tests unitarios del estado y persistencia/mapeo de `DuplicateCandidate` contra PostgreSQL 16.
- Verificar: `.\mvnw.cmd -Dtest=DuplicateCandidateTest,DuplicateCandidateIntegrationTest test`
- [x] Hecho

### 2. Implementar el contrato de listado, decisión y control de acceso

- Ficheros: `SearchController.java`, `DuplicateSearchService.java`, `DuplicateCandidateRepository.java`, DTOs/excepciones/tests de `search` y `docs/specs/search/spec.md`.
- Test que lo demuestra: tests de servicio y web para listar, confirmar, rechazar, ID inexistente, decisión repetida, razón inválida y control de roles (`requireAnyRole(Role.OPERATOR)`).
- Verificar: `.\mvnw.cmd -Dtest=DuplicateSearchServiceTest,SearchControllerTest test`
- [x] Hecho

## Verificación final

- [x] `.\mvnw.cmd -B verify` — cubierto por la ejecución del CI en GitHub Actions con Docker y Testcontainers.
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → test de listado y persistencia.
  - Criterio 2 → tests de confirmación/rechazo y DTO de respuesta.
  - Criterio 3 → test web de candidato inexistente (404, `DUPLICATE_CANDIDATE_NOT_FOUND`).
  - Criterio 4 → test de transición repetida (409, `DUPLICATE_CANDIDATE_ALREADY_DECIDED`).
  - Criterio 5 → test web de validación (422, `VALIDATION_ERROR`).
  - Criterio 6 → test de integración de Flyway y validación Hibernate (`DuplicateCandidateIntegrationTest` en CI).
  - Criterio 7 → tests de autenticación y autorización (401 `UNAUTHENTICATED`, 403 `FORBIDDEN`).
- [x] `docs/api/openapi.json` actualizado y validado con `OpenApiContractTest`.
- [x] `workspace.dsl` y ADR sin cambios: no cambia la estructura de módulos.

## ¿Qué haría fallar esto?

- Desajuste entre la migración y Hibernate → test de integración con PostgreSQL/Testcontainers.
- Cambio de estado inválido o exposición accidental de entidad → tests de servicio y web.
- Falta de verificación de roles → tests unitarios en servicio y web.

## Riesgos y notas

- No modificar código de `incidents`, `shared` ni otros módulos.
- La generación automática de sugerencias queda fuera de esta implementación.
- Los endpoints quedan protegidos para `Role.OPERATOR` mediante `CurrentUserService.requireAnyRole(Role.OPERATOR)`.
