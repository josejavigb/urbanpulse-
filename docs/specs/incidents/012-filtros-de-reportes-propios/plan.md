# Plan · 012 · Filtrar y ordenar reportes propios

Spec de [incidents/012](spec.md) · [Issue #193](https://github.com/josejavigb/urbanpulse-/issues/193) · [Spec y plan de origen](https://github.com/josejavigb/urbanpulse-/tree/56e22844d4d924475dc62cf20f35a93f16b13f0b/docs/specs/incidents/012-filtros-de-reportes-propios)

La spec aprobada el 30 de noviembre de 2026 fija el alcance. Fernando aprobó esta revisión del plan el 2 de diciembre de 2026.

## Punto de partida

- `MyIncidentsPage` abre la ruta `MY_INCIDENTS_PATH` con `useCursorList` y tamaño 20. `apiFetch` envía el JWT de la sesión. `IncidentController.findMine` exige `reporter=me`, y `IncidentService.findMine` obtiene el propietario con `CurrentUserService.currentUserId()`. `JwtCurrentUserService` valida la cabecera `Authorization: Bearer` antes de devolver el ID.
- `IncidentRepository` consulta `incidents` por `reporter_id`, con primera página y página siguiente separadas. Ambas ordenan por fecha e ID descendentes y reciben `Limit.of(pageSize + 1)`. Flyway ya creó `incidents_reporter_created_idx` sobre `(reporter_id, created_at DESC, id DESC)`.
- `shared.PageCursor` codifica `Instant|id` como Base64 URL sin relleno. También lo usan adjuntos, comentarios, auditoría de `identity` e historiales de asignación, estado y prioridad y notificaciones de `lifecycle`. `search` reutiliza su excepción de token inválido con cursores propios. La ampliación queda dentro de `incidents`.

## Contrato y paginación

`GET /api/v1/incidents?reporter=me&status=IN_PROGRESS&categoryId=7&sort=createdAtAsc&pageSize=20`

- `status` admite un `IncidentStatus`, `categoryId` un entero positivo y `sort` `createdAtDesc` o `createdAtAsc`. Son opcionales y se combinan con AND. `pageSize` va de 1 a 100 y vale 20 por defecto. `pageToken` es opaco y se envía en la página siguiente con los mismos criterios.
- La respuesta 200 conserva `items: IncidentSummary[]` y `nextPageToken`. El cursor sale de la última fila devuelta si la consulta obtuvo una más. En la última página o sin coincidencias vale `null`. Cualquier ID de categoría positivo puede filtrar reportes históricos; si no coincide ninguno se devuelve una página vacía.
- Mantener el ProblemDetail común. La falta de sesión devuelve 401. Una categoría no numérica o un estado que Spring no pueda convertir devuelven 400 `MALFORMED_REQUEST`; una categoría no positiva o un orden fuera del conjunto admitido devuelven 422 `VALIDATION_ERROR`. Un cursor ilegible o incompatible devuelve 400 `INVALID_PAGE_TOKEN`.
- La consulta por defecto, con orden descendente implícito o explícito y sin filtros, acepta y emite el cursor histórico. Una consulta con filtros o ascendente usa un cursor versionado de `incidents` ligado al `status`, `categoryId`, orden normalizado y propietario. El servicio obtiene el propietario autenticado en cada petición y lo aplica en el SQL, también al usar un cursor histórico. `pageSize` se puede ajustar entre páginas porque no cambia los criterios ni la posición.
- El predicado de continuación es `createdAt < fecha OR (createdAt = fecha AND id < idCursor)` en descendente. En ascendente se invierten ambos `<` por `>`. El filtro por propietario, los criterios activos y el predicado de continuación se aplican en PostgreSQL antes de ordenar y leer `pageSize + 1`.

## Pasos

### 1. Añadir la consulta filtrada y su cursor (45–60 min)

- **Archivos** `src/main/java/com/urbanpulse/backend/incidents/IncidentService.java`, `CitizenReportCriteria.java` y `CitizenReportCursor.java` en ese paquete, y `incidents/domain/IncidentRepository.java`. Pruebas en `src/test/java/com/urbanpulse/backend/incidents/IncidentListIntegrationTest.java`, `IncidentServiceTest.java` y `CitizenReportCursorTest.java` (nuevo).
- **Cambio** Conservar el camino histórico del servicio y añadir la variante para criterios activos. Aplicar `JpaSpecificationExecutor` y una consulta limitada con `findBy`, `sortBy` y `limit`, como en `AuditLogQueryService`, añadiendo solo los predicados necesarios. Mantener el índice existente y el `CursorPage<IncidentSummary>` de salida. El codec local distingue formatos y verifica criterios y propietario. Las pruebas existentes del camino histórico mantienen sus aserciones.
- **Criterios y pruebas** CA1, CA2, CA3 y CA4. `IncidentListIntegrationTest` usa PostgreSQL con dos propietarios, distintos estados y categorías y coincidencias más allá de la primera página sin filtros. Comprueba los filtros solos y combinados, página vacía, límite en SQL siguiendo el patrón de `IncidentMapQueryIntegrationTest`, y tres fechas idénticas recorridas a tamaño 1 en ambos sentidos hasta cursor nulo. `CitizenReportCursorTest` cubre ida y vuelta, versión y contenido inválidos y cambios de estado, categoría, orden o propietario. `IncidentServiceTest` conserva la cobertura de la consulta histórica y su límite.
- **Verificación desde la raíz** `.\mvnw.cmd '-Dtest=CitizenReportCursorTest,IncidentServiceTest,IncidentListIntegrationTest' test`.
- [x] Hecho. Comando ejecutado, 62 tests, 0 fallos, 0 errores, 0 omitidos. CA1 en `IncidentServiceTest.findMine_withoutToken_queriesFirstPageWithPageSizePlusOne` y `findMine_withToken_queriesRowsAfterCursor`. CA2 y CA3 en `IncidentListIntegrationTest.findMine_withCombinedFilters_findsOwnMatchesBeyondFirstUnfilteredPage`, `findMine_withFilteredTies_paginatesByIdInRequestedDirection` y `findCitizenReports_withMoreMatchesThanLimit_returnsOnlyBoundedRows`. CA4 en `CitizenReportCursorTest.decode_withDifferentScope_rejectsToken` y las pruebas de formato y posición de la misma clase.

### 2. Exponer los parámetros y regenerar el contrato (45–60 min)

- **Archivos** `src/main/java/com/urbanpulse/backend/incidents/web/IncidentController.java`, `src/test/java/com/urbanpulse/backend/incidents/web/IncidentControllerTest.java`, `src/test/java/com/urbanpulse/backend/incidents/IncidentListIntegrationTest.java` y `docs/api/openapi.json`.
- **Cambio** Añadir los parámetros opcionales, normalizar el orden y delegar en el camino correspondiente del servicio. Conservar `reporter=me`, el `operationId`, la respuesta y los valores de página. Regenerar la instantánea desde Springdoc con Docker activo y revisar que el cambio de contrato se acota a este GET.
- **Criterios y pruebas** CA1–CA5. `IncidentControllerTest` comprueba compatibilidad, delegación, tipos y restricciones con ProblemDetail. `IncidentListIntegrationTest` verifica vía HTTP la combinación de propietario y filtros, los empates, el fin de lista, una categoría positiva sin coincidencias y el 401 sin sesión. Genera un token con el formato histórico y lo acepta en la consulta por defecto. Al cambiar estado, categoría, orden o sesión prueba el rechazo del cursor versionado y al usar uno histórico en una consulta filtrada espera `INVALID_PAGE_TOKEN`. Un token histórico presentado en otra sesión mantiene el filtro del propietario autenticado.
- **Verificación desde la raíz** `.\mvnw.cmd '-Dtest=IncidentControllerTest,IncidentListIntegrationTest' test`, `.\mvnw.cmd '-Dtest=OpenApiContractTest' '-DupdateSnapshot=true' test` y `.\mvnw.cmd '-Dtest=OpenApiContractTest' test`.
- [x] Hecho. Comandos ejecutados con 52 tests dirigidos, 1 para regenerar OpenAPI y 1 para verificarlo, todos sin fallos, errores ni omisiones. CA1 y CA5 en `IncidentControllerTest.findMine_withDefaults_returns200WithPage`, `findMine_withFilters_passesTypedCriteriaAndOpaqueCursor`, los casos parametrizados de validación y `findMine_withInvalidToken_returns400`. CA1–CA4 en `IncidentListIntegrationTest.findMine_httpFilters_keepOwnerAndCriteriaAcrossPages`, `findMine_httpMismatchedCursors_returnInvalidPageToken` y `findMine_httpHistoricalCursor_isAcceptedAndKeepsAuthenticatedOwner`. El 401 se verifica en `findMine_httpWithoutSession_returns401`. El diff de OpenAPI solo añade parámetros al GET de reportes propios.

### 3. Verificar backend y registrar evidencia (20–40 min)

- **Archivos** Este `plan.md`, `spec.md` y `CHANGELOG.md` en la entrega conjunta.
- **Cambio y prueba** Ejecutar la suite completa, registrar para CA1–CA5 los métodos, los comandos y el resultado real. Pasar la spec a `implementada` cuando la evidencia esté completa. La entrada de `[Unreleased]` describe el cambio de API y bandeja en la misma PR.
- **Verificación desde la raíz** `.\mvnw.cmd -B verify`.
- [x] Hecho. `.\mvnw.cmd -B verify` con Java 17 y PostgreSQL en Testcontainers. 1.583 tests, 0 fallos, 0 errores, 0 omitidos. Incluye la verificación de OpenAPI y de las fronteras entre módulos.

## Integración y commits

Al preparar el plan, `origin/develop` está en `01e0032` y los cuatro documentos vienen de la cabecera `56e2284` de #265. La fusión de prueba señala un conflicto en `CHANGELOG.md`. Al iniciar la implementación, #265 seguía abierta. La rama `feature/filter-citizen-reports` parte de `origin/develop` e incorpora las dos specs aprobadas de #193 de esa cabecera y los dos planes revisados. #192 mantiene su propia revisión en #265. Si la documentación entra en `develop` en paralelo, conciliar los cuatro archivos con la versión integrada al actualizar la rama.

Orden previsto de commits:

1. `docs(incidents): detail citizen report filter plan` con las dos revisiones de planificación.
2. `feat(incidents): query citizen reports with scoped cursors` tras verificar el paso 1.
3. `feat(incidents): expose citizen report filters` con los tests web y la instantánea de API del paso 2.
4. Commits de la bandeja y de la evidencia final según el [plan de frontend/013](../../frontend/013-filtros-de-mis-incidencias/plan.md).

La PR conjunta va contra `develop`, con la plantilla, ambas specs, `enhancement`, `block: incidents`, `block: frontend`, `priority: low` y el hito `v0.2.0`. Usar `Closes #193` con API y bandeja verificadas y dejar la PR abierta para revisión.
