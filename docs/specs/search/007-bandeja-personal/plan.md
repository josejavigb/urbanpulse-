# Plan · 007 · Bandeja de incidencias del personal

Spec: [spec.md](spec.md)

## Pasos

### 1. Exponer una consulta paginada de incidencias en P2

- Ficheros: `src/main/java/com/urbanpulse/backend/incidents/IncidentService.java`, `IncidentRepository.java` y `src/test/java/com/urbanpulse/backend/incidents/IncidentInboxSearchIntegrationTest.java`.
- Test que lo demuestra: integración PostgreSQL para los filtros de estado, categoría, fecha y prioridad, y orden/paginación de P2.
- Verificar: `.\mvnw.cmd -Dtest=IncidentInboxSearchIntegrationTest test`
- [x] Hecho

### 2. Exponer el catálogo y el filtro de lote acotado en P5

- Ficheros: `src/main/java/com/urbanpulse/backend/urbancontext/UrbanContextService.java`, DTOs públicos de P5 y repositorios internos estrictamente necesarios.
- Test que lo demuestra: integración para el catálogo, coincidencia exacta, filtrado solo de IDs suministrados en lotes de hasta 101 y contexto aún no calculado.
- Verificar: `.\mvnw.cmd -Dtest=UrbanContextIntegrationTest test`
- [x] Hecho

### 3. Implementar filtros, valores iniciales por rol y orden paginado en P4

- Ficheros: fachada/DTOs públicos de `src/main/java/com/urbanpulse/backend/search/`, lógica interna en `search/domain/` y `src/test/java/com/urbanpulse/backend/search/`.
- Test que lo demuestra: `StaffIncidentInboxServiceTest` y `StaffIncidentInboxIntegrationTest`; cubrir filtros combinados, fecha inclusiva en `Europe/Madrid`, contexto pendiente, departamento vigente, prioridad nula, cursor por prioridad/fecha/ID y continuación en páginas parciales o vacías.
- Verificar: `.\mvnw.cmd -Dtest=StaffIncidentInboxServiceTest,StaffIncidentInboxIntegrationTest test`
- [x] Hecho

### 4. Añadir los endpoints de la bandeja y probar HTTP y permisos

- Ficheros: `src/main/java/com/urbanpulse/backend/search/web/`, `src/test/java/com/urbanpulse/backend/search/web/` y `docs/api/openapi.json`.
- Test que lo demuestra: tests web para respuestas correctas, filtros inválidos, cursor, 401 y 403; `OpenApiContractTest`.
- Verificar: `.\mvnw.cmd -Dtest=StaffIncidentInboxControllerTest,OpenApiContractTest -DupdateSnapshot=true test`
- [x] Hecho

### 5. Sustituir el placeholder de `/inbox` por la pantalla móvil y sus tests

- Ficheros: `frontend/src/features/search/inbox/`, `frontend/src/app/routes.tsx` y `CHANGELOG.md`.
- Test que lo demuestra: tests Vitest + Testing Library/MSW para los tres roles, filtros, carga, error, vacío y paginación.
- Verificar desde `frontend\`: `npm test`; `npm run lint`; `npm run build`.
- [x] Hecho

### 6. Revisar la arquitectura y ejecutar la verificación completa

- Ficheros: `AGENTS.md`, `docs/architecture/adrs/0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md`, `docs/architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md`, `docs/architecture/workspace.dsl`, `docs/specs/search/007-bandeja-personal/spec.md`.
- Test que lo demuestra: `ModularityTests`, `OpenApiContractTest` y suite backend/frontend.
- Verificar: `.\mvnw.cmd -B verify`; desde `frontend\`: `npm run lint`, `npm run build`, `npm test`.
- [x] Hecho

## Verificación final

- [x] `.\mvnw.cmd -B verify` en verde: 1396 tests, 0 fallos, 0 errores.
- [x] `npm run lint`, `npm run build` y `npm test` en verde: 39 ficheros, 374 tests pasados.
- [x] Cada criterio de aceptación tiene al menos un test:
  - Criterios 1–2 → `StaffIncidentInboxServiceTest` y `StaffIncidentInboxIntegrationTest`.
  - Criterios 3–4 → `StaffIncidentInboxIntegrationTest`.
  - Criterios 5–6 → `StaffIncidentInboxIntegrationTest` y tests de `UrbanContextService`.
  - Criterio 7 → `StaffIncidentInboxControllerTest`.
  - Criterio 8 → `InboxPage.test.tsx`.
- [x] `docs/api/openapi.json` regenerado y verificado.
- [x] `workspace.dsl` y ADR actualizados; ADR-0014 y ADR-0015 aceptados.

## ¿Qué haría fallar esto?

- Acceder desde P4 a repositorios o subpaquetes de otro módulo → `ModularityTests` y revisión de fronteras.
- Usar `PageCursor` (que no representa el orden por prioridad ascendente) y saltar filas al filtrar lotes → tests del cursor de search con prioridad, fecha, ID y continuación tras páginas parciales/vacías.
- Ignorar zonas horarias o el horario estacional → tests de límites de fecha alrededor del cambio horario de `Europe/Madrid`.
- No incluir incidencias cuyo contexto aún no se ha calculado → test de integración del filtro por distrito.
- Diferencias entre la API documentada y la publicada → `OpenApiContractTest` y `npm run build`.

## Riesgos y notas

- El build no debe empezar hasta que PR #128 haya integrado en `develop` la estructura de `search`, para no duplicar el refactor RF16, y hasta que ADR-0014/0015 y las nuevas APIs públicas tengan la revisión acordada.
- P2 debe ofrecer el filtro por prioridad, porque es propietaria de `Incident.priority`; P3 solo aporta el departamento mediante `AssignmentService.incidentIdsAssignedTo`, conforme a ADR-0014.
- El filtro de departamento conserva la deuda D-L8 (lista completa de IDs). El método nuevo de P5 limita cada consulta a los IDs candidatos de una página, nunca devuelve el total de incidencias del distrito.
- La página puede tener menos resultados o estar vacía y tener token de continuación cuando P5 descarta candidatos; la pantalla debe permitir avanzar en ese caso.
- La issue #148 sigue pendiente de añadirse al Project UrbanPulse porque la credencial disponible no permite editar Projects.
