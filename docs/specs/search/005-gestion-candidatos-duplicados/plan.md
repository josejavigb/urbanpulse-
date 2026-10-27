# Plan · 005 · Gestión de candidatos a incidencias duplicadas

Spec: [spec.md](spec.md)

## Pasos

### 1. Alinear modelo y esquema de `search`

- Ficheros: `DuplicateCandidate.java`, nuevo enum y excepción de estado en `search`, `DuplicateCandidateRepository.java`, ajuste de tipos de ID en `DuplicateSearchService.java` y `SearchController.java`, nueva migración `V<yyyyMMddHHmm>__search_create_duplicate_candidates.sql`.
- Test que lo demuestra: tests unitarios del estado y persistencia/mapeo de `DuplicateCandidate` contra PostgreSQL 16.
- Verificar: `.\mvnw.cmd -Dtest=DuplicateCandidateTest,DuplicateCandidateIntegrationTest test`
- [ ] Hecho

### 2. Implementar el contrato de listado y decisión

- Ficheros: `SearchController.java`, `DuplicateSearchService.java`, `DuplicateCandidateRepository.java`, DTOs/excepciones/tests de `search` y `docs/specs/search/spec.md`.
- Test que lo demuestra: tests de servicio y web para listar, confirmar, rechazar, ID inexistente, decisión repetida y razón inválida.
- Verificar: `.\mvnw.cmd -Dtest=DuplicateSearchServiceTest,SearchControllerTest test`
- [x] Hecho — 9 tests, 0 fallos, 0 errores.

## Verificación final

- [ ] `.\mvnw.cmd -B verify` — no pudo completarse: los tests de integración requieren Docker y Testcontainers no encontró un entorno Docker válido.
- [ ] Cada criterio de aceptación tiene su test:
  - Criterio 1 → test de listado y persistencia.
  - Criterio 2 → tests de confirmación/rechazo y DTO de respuesta.
  - Criterio 3 → test web de candidato inexistente.
  - Criterio 4 → test de transición repetida.
  - Criterio 5 → test web de validación.
  - Criterio 6 → test de integración de Flyway y validación Hibernate.
- [ ] `docs/api/openapi.json` se mantiene pendiente según la implementación actual de ADR-0008 (#39); no existe aún el snapshot ni `OpenApiContractTest`.
- [ ] `workspace.dsl` y ADR sin cambios: no cambia la estructura de módulos.

## ¿Qué haría fallar esto?

- Desajuste entre la migración y Hibernate → test de integración con PostgreSQL/Testcontainers.
- Cambio de estado inválido o exposición accidental de entidad → tests de servicio y web.

## Riesgos y notas

- No modificar código de `incidents`, `shared` ni otros módulos.
- La generación automática de sugerencias y el control de acceso quedan fuera de esta implementación.
- `.\mvnw.cmd -Dtest=DuplicateCandidateTest test`: 6 tests, 0 fallos, 0 errores.
- `.\mvnw.cmd -Dtest=DuplicateCandidateIntegrationTest test`: bloqueado al iniciar por falta de Docker; la migración aún necesita validación real con PostgreSQL.
- `.\mvnw.cmd -Dtest=ModularityTests test`: 2 tests, 0 fallos, 0 errores.
- `.\mvnw.cmd -B -Dtest=DuplicateCandidateTest,DuplicateSearchServiceTest,SearchControllerTest test`: 15 tests, 0 fallos, 0 errores.
