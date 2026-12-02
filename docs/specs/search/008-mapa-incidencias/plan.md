# Plan · 008 · Mapa de incidencias: consulta geográfica

Spec: [spec.md](spec.md) · Issue [#180](https://github.com/josejavigb/urbanpulse-/issues/180).
Estado del plan: **aprobado por Juanjo, implementación autorizada el 2026-11-15**. Su instrucción posterior autoriza commits, push y PR; no merge. Evidencia de ejecución al final.

## Condiciones de inicio

- Revisar este plan, incluidos 0,5° por eje, `limit` 500/1000 y orden por antigüedad/ID. El contrato funcional de Javier y el visto bueno de Fernando constan en la spec.
- Formalizar la excepción a ADR-0008 antes del código. Juanjo autoriza expresamente implementar con el ADR en `proposed`; la aceptación formal por dos personas, según `docs/architecture/adrs/README.md`, queda pendiente antes de integrar. No se requiere una tecnología nueva.
- Volver a comprobar `develop`, la issue #180 y el siguiente número ADR antes de empezar. Base revisada: `50b3950`; rama actual: `feature/incident-map-endpoint`.
- Mantener el alcance RF08. Solo se registran las dependencias de experimentos; no se preparan k6, métricas, datos ni pantallas.
- No commit, push ni merge sin instrucción. PR posterior contra `develop`, con CI y revisión humana.

## Archivos y responsabilidades

Las rutas Java se refieren a `src/main/java/com/urbanpulse/backend/`; las de tests, a `src/test/java/com/urbanpulse/backend/`.

### Cambios propios de search — revisión de Javier

Nuevos:
- `search/IncidentMapFilters.java`: límites decimales y filtros del servicio; no incluye distrito/departamento.
- `search/InvalidIncidentMapFilterException.java`: validación semántica mediante `shared.ValidationDomainException`.
- `search/IncidentMapService.java`: rol, validación, fechas, una llamada a P2 y mapeo.
- `search/IncidentMapPoint.java`, `search/IncidentMapResponse.java`: los nueve campos y el sobre acordado.
- `search/web/IncidentMapQuery.java`: entrada con Bean Validation, límites `BigDecimal`, fechas y `limit`.
- `search/web/IncidentMapController.java`: GET independiente en `/api/v1/search/map-incidents`.

No se modifican `StaffIncidentInboxService`, sus DTO/controlador ni `CursorPage`.

### Integración necesaria en incidents / P2 — revisión de Fernando

Nuevos, todos en el paquete raíz público:
- `incidents/IncidentMapCriteria.java`: `GeoBoundingBox`, `IncidentSearchCriteria` y límite validado.
- `incidents/IncidentMapCandidate.java`: proyección de los nueve campos necesarios.
- `incidents/IncidentMapResult.java`: lote inmutable y `truncated`.

Modificados:
- `incidents/IncidentService.java`: añadir `findForMap(IncidentMapCriteria)`, lectura transaccional, límite 1–1000, consulta de L+1, recorte y truncado.
- `incidents/domain/IncidentRepository.java`: añadir `findMapCandidates`, proyección limitada y filtros SQL/JPQL propios de RF08.

`search` no importa `incidents.domain`, repositorios ni entidades; solo fachada, criterios y DTO raíz. Fernando revisa estos cinco archivos. No se modifican entidad, esquema, consultas RF07/duplicados ni reglas de creación.

### Tests nuevos

- `incidents/IncidentMapCriteriaTest.java`.
- `incidents/IncidentMapFacadeTest.java`.
- `incidents/IncidentMapQueryIntegrationTest.java`.
- `search/IncidentMapServiceTest.java`.
- `search/web/IncidentMapControllerTest.java`.
- `search/IncidentMapAuthenticatedHttpTest.java`.
- `search/IncidentMapOpenApiContractTest.java`.

Se ejecutan, sin debilitarlos, los tests existentes de RF07, `ModularityTests` y `OpenApiContractTest`.

### Documentación y contrato

- Spec y este plan, al documentar avances aprobados y evidencia.
- `docs/architecture/adrs/0016-permitir-respuesta-acotada-sin-cursor-para-el-mapa.md` (número a reconfirmar antes de crear).
- `docs/architecture/adrs/README.md`: índice del nuevo ADR.
- `docs/specs/search/deuda-tecnica.md`: nueva tabla con columnas de AGENTS; D-S1 registra valores iniciales de extensión/límite y revisión con evidencia de capacidad/frontend. No es una medición ni autoriza optimizaciones.
- `docs/api/openapi.json`: generado, nunca editado manualmente.
- `CHANGELOG.md`: entrada propia bajo `[Unreleased] → Added`.

No se prevén cambios en `AGENTS.md`, C4, `shared`, `identity`, `urbancontext`, `lifecycle`, frontend, configuración, dependencias, migraciones o infraestructura.

## Pasos

Pasos de aproximadamente 15–60 minutos. Si alguno crece, se subdivide manteniendo estos archivos y criterios; no se amplía alcance.

### 1. Formalizar la excepción arquitectónica — documentación

- Ficheros: ADR-0016, su índice, deuda técnica de search y entrada de CHANGELOG; enlazar desde la spec.
- Registrar: excepción exclusiva de RF08 a cursor/máximo 100; `limit` 500/1000, `items/truncated`, L+1 sin COUNT, aviso del consumidor y revisión posterior por métricas.
- Alternativas: cursor normal, truncado silencioso y selección acotada explícita. Esta última es el acuerdo funcional; no se modifica el texto aceptado de ADR-0008.
- Iniciar ADR en `proposed`; aceptación solo con las dos revisiones que exige el proceso. No cambiar estado automáticamente por mensajes previos. La instrucción posterior de Juanjo autoriza implementar y mantener pendiente esa aceptación formal para integración.
- Test que lo demuestra: revisión documental de coherencia; todavía no existe comportamiento ejecutable.
- Verificar: `git diff --check`; comprobar índice y enlaces. No se ejecuta Maven para un cambio exclusivamente documental.
- [x] Hecho

### 2. Definir la API pública mínima de P2 — Fernando

- Ficheros: nuevos `IncidentMapCriteria`, `IncidentMapCandidate`, `IncidentMapResult`; tests `IncidentMapCriteriaTest`.
- Reutilizar `IncidentSearchCriteria` y `GeoBoundingBox` sin alterarlos. El criterio no admite límite fuera de 1–1000, referencias nulas ni una caja degenerada. El límite de extensión HTTP se comprueba antes de construir este criterio.
- Lote inmutable; campos y nulos coinciden con la spec. Ningún DTO expone una entidad.
- Test que lo demuestra: `IncidentMapCriteriaTest.criteria_invalidLimit_rejected`, `criteria_invalidBoundsOrFilters_rejected` y `result_items_areImmutableCopy`.
- Verificar: `./mvnw -Dtest=IncidentMapCriteriaTest,ModularityTests test`.
- [x] Hecho

### 3. Consultar P2 con filtros y orden antes del límite — Fernando

- Ficheros: `IncidentService`, `IncidentRepository`; tests `IncidentMapFacadeTest` y `IncidentMapQueryIntegrationTest`.
- Añadir query de proyección DTO, bordes inclusivos y coordenadas válidas; estados/categoría/fechas/prioridad antes de `Limit.of(limit + 1)`. Usar el patrón existente de flags/valores tipados para filtros opcionales: evita parámetros nulos sin tipo en PostgreSQL.
- Orden CASE para prioridad conocida, nula al final, creación ASC e ID ASC. No se modifica la query de la bandeja.
- La fachada obtiene L+1, entrega como máximo L y calcula `truncated`; no usa `Page`, COUNT, locks de escritura, detalles por ID o asociaciones de otros módulos.
- Tests: matriz de filtros y bordes; orden completo/desempate; N=0, L-1, L, L+1; L=1 y L=1000 (1001 candidatos); estados de contexto irrelevantes.
- Verificación de coste estructural: unitario verifica `Limit.of(L+1)` y una llamada al repositorio. Integración aísla el SQL de la consulta con un `StatementInspector` de test (anidado en el test y sin dependencia nueva): una selección de proyección con límite, sin COUNT ni lecturas por ID. Se excluyen preparación de fixtures y SQL ajeno de listeners. No es un benchmark.
- Fixtures de prueba mediante JDBC/persistencia de P2, con IDs/categorías únicos y transacciones aisladas; no se usan altas masivas que disparen eventos solo para preparar este test.
- Coordenadas inválidas: NaN/infinito/fuera de rango si PostgreSQL y esquema permiten insertarlas; no se relaja NOT NULL para fabricar casos imposibles.
- Verificar: `./mvnw -Dtest=IncidentMapCriteriaTest,IncidentMapFacadeTest,IncidentMapQueryIntegrationTest,IncidentInboxSearchIntegrationTest test`.
- [x] Hecho

### 4. Servicio de search, área máxima y filtros — Javier

- Ficheros: `IncidentMapFilters`, `InvalidIncidentMapFilterException`, `IncidentMapService`, `IncidentMapPoint`, `IncidentMapResponse`; test `IncidentMapServiceTest`.
- Comprobar rol al entrar. Validar límites decimales, obligatoriedad, rango, orden y amplitud `<= new BigDecimal("0.5")` por eje; error común 422 con campo. Solo después convertir a `GeoBoundingBox` y llamar a P2.
- Probar también cajas exactas con extremos decimales negativos de Málaga, evitando que la resta binaria vuelva inválido un intervalo permitido. No añadir tolerancia ni cálculo geodésico.
- Resolver `limit` omitido a 500 y validar 1–1000; una categoría inválida, estados vacíos y fechas invertidas reciben el error común. Validar el desbordamiento del día posterior en `createdTo`.
- Estados omitidos: todos; fechas con inicio/día siguiente en Europe/Madrid, como RF07. No extraer ni refactorizar lógica de RF07 en esta entrega.
- Una llamada a `IncidentService.findForMap`, mapeo de los nueve campos y propagación de `truncated`; ningún catálogo por punto, detalle por ID, contexto o asignación.
- Tests de `IncidentMapServiceTest`: `search_unauthorized_checksRoleBeforeP2OrCatalog`, `search_invalidBounds_rejectsBeforeP2`, `search_exactDecimalMaximum_acceptsAndDefaultsToAllStatuses`, `search_invalidLimit_returnsValidationError`, `search_catalogAndEmptyStatuses_validateBeforeP2`, `search_dates_translateInclusiveMadridDaysAcrossDst`, `search_invertedOrOverflowingDates_rejects`, `search_points_mapsAllFieldsAndCallsFacadeOnce`.
- Verificar: `./mvnw -Dtest=IncidentMapServiceTest,StaffIncidentInboxServiceTest test`.
- [x] Hecho

### 5. Controlador y contrato HTTP — Javier

- Ficheros: `IncidentMapQuery`, `IncidentMapController`; test `IncidentMapControllerTest`.
- Record de entrada con cuatro `BigDecimal` obligatorios, Bean Validation, nombres de filtros existentes y `Integer limit`; solo los parámetros acordados en la firma. No se introduce `pageSize` ni `pageToken`.
- Reutilizar manejador ProblemDetail y X-Request-ID. Describir en springdoc máximo de amplitud, límite/truncado, enums, fechas, UTC y nulabilidad de dirección/prioridad.
- Tests de `IncidentMapControllerTest`: `search_validRequest_returnsOnlyMapEnvelopeAndNineFields` (incluye nulos), `search_missingBound_returns422` (incluye trazabilidad/campo), `search_invalidSemanticParameter_returns422`, `search_uninterpretableParameter_returns400` y `search_exactMaximumAreaAndLimit_areAccepted`.
- Verificar: `./mvnw -Dtest=IncidentMapControllerTest,StaffIncidentInboxControllerTest test`.
- En este paso cambia la API: al acabar, regenerar la instantánea mediante el comando del paso 7 para no dejar un cambio de contrato sin su archivo generado; el paso 7 añade las aserciones específicas y revisa el diff final.
- [x] Hecho

### 6. Integración real de HTTP, JWT y fachada

- Ficheros: `IncidentMapAuthenticatedHttpTest`; sin cambios funcionales adicionales salvo fallos dentro del alcance ya aprobado.
- Testcontainers PostgreSQL 16 y JWT real; `CurrentUserService` solo se simula en pruebas unitarias/web que no verifican autenticación.
- `search_eachStaffRole_canReadPointWithoutUrbanContext` (incluye amplitud exacta 0,5°), `search_missingInvalidAndExpiredToken_returnsCommon401Codes`, `search_citizen_isForbidden` y `search_combinedFilters_returnsTruncationWithoutCursor`.
- La preparación de datos no depende de `DevCurrentUserService`, catálogos de demo ni fuentes municipales externas; no se necesitan SMTP ni teselas.
- Verificar: `./mvnw -Dtest=IncidentMapAuthenticatedHttpTest,ModularityTests test`.
- [x] Hecho

### 7. Contrato generado, regresiones y cierre verificable

- Ficheros: `IncidentMapOpenApiContractTest`, `docs/api/openapi.json`, spec/plan y entrada propia de CHANGELOG.
- Test específico del contrato: `apiDocs_map_usesLimitAndTruncatedWithoutCursor`, `apiDocs_map_documentsRequiredBoundsAndLimit`, `apiDocs_inbox_keepsCursorAndMaximum100`. Aserciones sobre el OpenAPI servido; el snapshot completo sigue a cargo de `OpenApiContractTest`.
- Regenerar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`; repetir y comprobar que la segunda generación no produce diferencias nuevas.
- Verificar sin actualización: `./mvnw -Dtest=IncidentMapOpenApiContractTest,OpenApiContractTest,ModularityTests test`.
- Ejecutar al final `./mvnw -B verify`; guardar resumen real y revisar todos los criterios. RF07 y los consumidores existentes no cambian; no se ejecutan ni modifican pruebas frontend por un cambio exclusivamente backend.
- Antes de PR: actualizar la base si cambió develop, regenerar el contrato desde el código combinado y repetir comprobaciones pertinentes y suite completa. No hacer merge de PR.
- PR funcional futura: enlazar spec/plan, `Closes #180`, plantilla del repositorio, CI y revisiones de Javier/Fernando. Una PR documental previa usaría `Refs #180`.
- Solo al finalizar implementación y pruebas se cambiará la spec a `implementada`; no ahora.
- [x] Hecho

### 8. Ocultar los duplicados confirmados — Javier

`search` lee de su propia tabla `duplicate_candidates` los `duplicateIncidentId` con estado `CONFIRMED` y los pasa en `IncidentMapCriteria.excludedIncidentIds`; P2 los excluye en la misma consulta (`not in`), antes del límite. Ficheros: `DuplicateCandidateRepository`, `IncidentMapService`, `IncidentMapCriteria`, `IncidentService`, `IncidentRepository` (Fernando revisa los tres de P2). Tests: `IncidentMapServiceTest`, `IncidentMapQueryIntegrationTest` y `IncidentMapAuthenticatedHttpTest` (criterio 14). Verificar con `./mvnw -Dtest='IncidentMap*' test`.

## Verificación final

- [x] Plan aprobado e implementación expresamente autorizada por Juanjo; ADR creado en `proposed`, aceptación formal pendiente para integración.
- [x] `./mvnw -B verify` en verde; pegar resumen real, no cifras de una ejecución anterior.
- [x] Cada criterio tiene su test según la matriz siguiente.
- [x] Instantánea OpenAPI generada, segunda generación estable y verificación sin actualización.
- [x] RF08 no publica ni acepta cursor como parte de su contrato; RF07 mantiene cursor y máximo 100.
- [x] Ningún acceso cruzado a entidades/repositorios, ni llamadas RF08 a contexto/asignaciones.
- [x] Una query limitada a L+1, proyección de nueve campos, sin COUNT/detalles por punto.
- [x] No hay migraciones, índices, PostGIS, caché ni cambios frontend.
- [x] ADR e índice coherentes. C4 sin cambios: no se añade relación ni contenedor.
- [x] Spec/plan/CHANGELOG y deuda propia actualizados; solo evidencia comprobada.

### Matriz criterio → pruebas previstas

| Criterio de spec | Pruebas |
|---|---|
| CA1: roles permitidos y área inclusiva | `IncidentMapAuthenticatedHttpTest.search_eachStaffRole_canReadPointWithoutUrbanContext`; `IncidentMapQueryIntegrationTest.findForMap_boundsAndCombinedFilters_applyBeforeLimit` |
| CA2: 401/403 | `IncidentMapAuthenticatedHttpTest.search_missingInvalidAndExpiredToken_returnsCommon401Codes`, `search_citizen_isForbidden`; `IncidentMapServiceTest.search_unauthorized_checksRoleBeforeP2OrCatalog` |
| CA3: coordenadas inválidas y sintaxis | `IncidentMapServiceTest.search_invalidBounds_rejectsBeforeP2`; `IncidentMapControllerTest.search_missingBound_returns422`, `search_invalidSemanticParameter_returns422`, `search_uninterpretableParameter_returns400` |
| CA4: extensión máxima | `IncidentMapServiceTest.search_exactDecimalMaximum_acceptsAndDefaultsToAllStatuses`, `search_invalidBounds_rejectsBeforeP2`; `IncidentMapControllerTest.search_invalidSemanticParameter_returns422`, `search_exactMaximumAreaAndLimit_areAccepted` |
| CA5: filtros y estados iniciales | `IncidentMapQueryIntegrationTest.findForMap_boundsAndCombinedFilters_applyBeforeLimit`; `IncidentMapServiceTest.search_exactDecimalMaximum_acceptsAndDefaultsToAllStatuses`, `search_catalogAndEmptyStatuses_validateBeforeP2`; HTTP `search_combinedFilters_returnsTruncationWithoutCursor` |
| CA6: fechas/horario estacional | `IncidentMapServiceTest.search_dates_translateInclusiveMadridDaysAcrossDst`, `search_invertedOrOverflowingDates_rejects`; `IncidentMapQueryIntegrationTest.findForMap_boundsAndCombinedFilters_applyBeforeLimit` |
| CA7: límite y truncado | `IncidentMapFacadeTest.findForMap_countRelativeToLimit_returnsBoundedItemsAndExactTruncation`; `IncidentMapQueryIntegrationTest.findForMap_countAtBoundary_setsExactTruncation`; `IncidentMapControllerTest.search_invalidSemanticParameter_returns422` |
| CA8: orden determinista | `IncidentMapQueryIntegrationTest.findForMap_prioritiesAndTies_orderNullLastThenOldestAndId` |
| CA9: DTO/sobre | `IncidentMapControllerTest.search_validRequest_returnsOnlyMapEnvelopeAndNineFields`; `IncidentMapServiceTest.search_points_mapsAllFieldsAndCallsFacadeOnce` |
| CA10: coordenadas/contexto | `IncidentMapQueryIntegrationTest.findForMap_invalidCoordinates_doNotCountTowardsTruncation`; `IncidentMapAuthenticatedHttpTest.search_eachStaffRole_canReadPointWithoutUrbanContext` |
| CA11: materialización y SQL | `IncidentMapFacadeTest.findForMap_countRelativeToLimit_returnsBoundedItemsAndExactTruncation`; `IncidentMapQueryIntegrationTest.findForMap_sql_isOneLimitedProjectionWithoutCountOrDetails` |
| CA12: fronteras | `ModularityTests`; `IncidentMapServiceTest.search_points_mapsAllFieldsAndCallsFacadeOnce` y revisión de imports/dependencias |
| CA13: OpenAPI/excepción/RF07 | `IncidentMapOpenApiContractTest`; `OpenApiContractTest`; `IncidentInboxSearchIntegrationTest`, `StaffIncidentInboxServiceTest`, `StaffIncidentInboxControllerTest`; revisión humana del ADR |

Nombres reales de métodos implementados. CA13 se verifica mediante `IncidentMapOpenApiContractTest.apiDocs_map_usesLimitAndTruncatedWithoutCursor`, `apiDocs_map_documentsRequiredBoundsAndLimit` y `apiDocs_inbox_keepsCursorAndMaximum100`; la aceptación formal del ADR sigue siendo revisión humana, no un test.

## ¿Qué haría fallar esto?

- Aplicar límite antes de filtros: devuelve pocos puntos o truncado falso → fixtures con coincidencias que solo aparecen después de muchas filas no coincidentes.
- Usar COUNT, paginación de Spring `Page` o detalles por ID → inspección SQL aislada y verificación de llamadas/límite.
- Orden alfabético de enums o fecha/ID sin desempate → fixture con todas las prioridades, nula, fechas iguales y más de L resultados.
- Confundir N=L con truncado → matriz 0/L-1/L/L+1.
- Rechazar 0,5° exactos por punto flotante → entrada decimal y pruebas con extremos negativos y ambos ejes; no aplicar tolerancia expansiva.
- Devolver 400 para límites ausentes → límites anulables con Bean Validation/validación semántica, tests 422 antes de P2.
- Romper RF07 o introducir internals → regresiones existentes y ModularityTests.
- Dar por aprobado un ADR sin revisión → conservar `proposed` y exigir la revisión formal antes de integración.

## Riesgos y notas

- Sin índices, un límite de 1001 filas devueltas puede seguir examinando/ordenando muchas filas. No se atribuye mejora de capacidad a la consulta sin medir.
- Los límites 500/1000 y 0,5° son presupuestos iniciales de producto revisables; su revisión se registra en D-S1, con métricas de capacidad y experiencia del frontend.
- Título y dirección variables: puntos limitados no equivalen a un presupuesto fijo de bytes.
- No hay consistencia de snapshot entre lecturas; el mapa no promete representar todas las incidencias si `truncated` es verdadero.
- Exp2/Exp3 y análisis de dropped_iterations esperan al kit/métricas de Fernando, datos de José y congelación final; este plan no prepara esos entregables.
- Project y milestone de #180 siguen pendientes de poder verificarse/gestionarse con herramientas autenticadas; no se inventan ni se reutiliza un hito cerrado.


## Revisión de cambios de Javi · 2026-12-02

- Comprobados los commits `6217f37`–`cfc85d7`: OPERATOR/ADMIN admitidos, TECHNICIAN denegado con 403 y deuda D-S2; duplicados CONFIRMED excluidos en P2 antes de límite/truncado. No se revierten los cambios de su responsable.
- Se completa CA14 en HTTP: PENDING y REJECTED siguen visibles; varios duplicados de prioridad alta no consumen el límite de un punto visible ni generan truncado falso; solo duplicados en el área produce vacío sin truncado.
- Verificación local: `./mvnw -B '-Dtest=IncidentMap*Test,IncidentInboxSearchIntegrationTest,StaffIncidentInbox*Test,ModularityTests,OpenApiContractTest' test` → 107 tests, 0 fallos/errores/omitidos; BUILD SUCCESS. No se altera ni regenera el contrato: solo se añaden comprobaciones del comportamiento ya incorporado por Javi. La suite general se ejecuta en el CI del nuevo commit.
- La referencia de pertenencias y la habilitación futura del técnico siguen dependiendo de #192/#225. Para la entrega restringida a operador/administrador falta la nueva revisión de Fernando sobre los cambios de la fachada P2 y la aceptación formal de ADR-0016 según el proceso; no se hace merge automáticamente.
- La respuesta de puntos sigue acotada; la búsqueda de IDs de duplicados confirmados materializa una lista global, por lo que no se afirma coste total acotado ni capacidad medida. Revisar ese coste con los experimentos, sin añadir índices ni optimizaciones anticipadas.

## Actualización de rama · 2026-11-30

- Incorporado `develop b1367db` a la rama de #181. Conflicto limitado a CHANGELOG, resuelto conservando ambas aportaciones; ningún comportamiento ajeno elegido ni refactorizado.
- OpenAPI regenerado con `OpenApiContractTest -DupdateSnapshot=true`: BUILD SUCCESS. Comparación estructural contra el nuevo develop: rutas y esquemas previos idénticos. La suite completa se ejecuta después sin actualizar el snapshot.
- **Ámbito del técnico:** hasta que #192 y #225 permitan saber el departamento del técnico, el mapa solo admite `OPERATOR` y `ADMIN`; `TECHNICIAN` recibe 403 sin consultar `incidents`, como se acordó en la revisión de #181. Al integrarse, se vuelve a admitir aplicando su ámbito antes de `limit` y `truncated`, con dos técnicos de ámbitos distintos y pruebas por API directa (deuda D-S2).
- Esta actualización no implementa la autorización pendiente, no acepta ADR-0016 ni habilita mediciones. Kit/observabilidad/SLO: Nacho (#237); dataset/restauración: José; capacidad: Juanjo; pico: Javi, según el reparto actual.

## Resolución de conflictos · 2026-12-02

- Comprobados #181 con GitHub CLI y estado local antes de seleccionar la rama. Incorporado `develop a4ca30a` sobre la cabeza revisada `8caf68e`, conservando las aportaciones de Javi.
- Conflictos únicamente en `CHANGELOG.md` e índice de ADR; resueltos conservando la entrada RF08 y la propuesta AEMET de #274, y las entradas 0016/0017 con sus estados previos. Ningún cambio manual en módulos ajenos, código productivo, contrato OpenAPI, migraciones o ADR existentes.
- Verificación específica tras resolver: `IncidentMap*Test`, `IncidentInboxSearchIntegrationTest`, `StaffIncidentInbox*Test`, `ModularityTests` y `OpenApiContractTest`: **107 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**. Contrato verificado sin actualizar snapshot. Índice/enlaces de ADR y `git diff --check` correctos; la suite general vuelve a ejecutarse en el CI de la PR.
- Fernando aprobó la fachada/consulta P2 y la entrega OPERATOR/ADMIN en la [revisión del 2026-12-02](https://github.com/josejavigb/urbanpulse-/pull/181#pullrequestreview-6153820617). Esta resolución no cambia la autorización, no habilita TECHNICIAN ni formaliza la aceptación de ADR-0016. No se hace merge de la PR.

## Cierre documental posterior · 2026-12-02

- Registrada la aceptación de ADR-0016 con las revisiones humanas explícitas de Javier y José, más la aprobación de Fernando sobre P2/entrega restringida; enlaces y fechas en el ADR. Cumple el punto 4 del proceso de `docs/architecture/adrs/README.md`. No se añade ni modifica una decisión arquitectónica.
- Actualizados índice de ADR, resumen de arquitectura, lista de decisiones vigentes de AGENTS, CHANGELOG y estado actual de esta spec. Las notas históricas de propuesta/revisión pendiente anteriores quedan superadas por este cierre.
- Sin cambios de backend, frontend, contrato, C4, esquema ni permisos; no se habilita el técnico ni se hace merge. La preparación de mediciones sigue esperando el kit real de #237 y la congelación del sistema.

## Evidencia de ejecución local antes de publicar · 2026-11-15

- Base final comprobada con fetch: `develop 50b3950`; rama `feature/incident-map-endpoint`. Sin commits, push, PR ni merge.
- Paso documental creado primero; las pruebas nuevas se añadieron antes de su implementación. La toolchain inicial no podía compilar Java 17: se utilizó el JDK 17 ya preparado en el entorno y el proxy Maven, fuera del repositorio. No se modificaron POM ni configuración del proyecto.
- P2 + regresión de consulta de bandeja + modularidad: **26 tests, 0 fallos, 0 errores, 0 omitidos**.
- Servicio search + regresión de servicio RF07: **30 tests, 0 fallos, 0 errores, 0 omitidos**.
- Controladores RF08/RF07: **34 tests, 0 fallos, 0 errores, 0 omitidos**.
- Verificación específica final: `./mvnw -B '-Dtest=IncidentMap*Test,IncidentInboxSearchIntegrationTest,StaffIncidentInbox*Test,ModularityTests,OpenApiContractTest' test`: **102 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**.
- Pruebas nuevas RF08: **83 casos en siete clases**.
- `OpenApiContractTest -DupdateSnapshot=true` ejecutado; segunda generación idéntica comprobada con SHA-256. Verificación posterior sin actualización en la ejecución específica y la suite completa.
- Comparación estructural contra OpenAPI de develop: ninguna ruta ni esquema anterior alterados; solo endpoint RF08 y sus dos esquemas nuevos.
- `./mvnw -B verify`: **Tests run: 1521, Failures: 0, Errors: 0, Skipped: 0; BUILD SUCCESS**, empaquetado incluido. Duración: 3 min 45 s.
- Comandos ejecutados con `JAVA_HOME=/workspace/.setup/urbanpulse/jdk-17` y ajustes de proxy/confianza Maven externos al repo; no se desactivó verificación TLS.
- `git diff --check`, revisión de alcance, enlaces y archivos nuevos sin espacios finales: correctos. Cinco archivos existentes modificados y 21 nuevos; sin staging.

### Concreciones durante la implementación

- El contrato común de identidad devuelve `UNAUTHENTICATED` sin token e `INVALID_TOKEN` para inválido/caducado, ambos 401. Se ha corregido la descripción de la spec y se verifica con JWT real; identidad no cambia.
- El binding de `@ModelAttribute` necesita distinguir errores de conversión (400) y restricciones/no finitos (422). El controlador clasifica esos errores de entrada y los entrega al manejador común; no hay manejador nuevo ni cambios de shared.
- `operationId = searchMapIncidents` evita que springdoc renombre operaciones anteriores con el mismo nombre Java. Respuesta explícita `application/json`. Se ha verificado la conservación íntegra de RF07 y del resto del contrato.
- Los nombres de métodos de tests se ajustaron a la convención local y la matriz refleja los nombres reales.
- Sin desviaciones de alcance, esquema o contrato funcional acordado. La autorización posterior de Juanjo permite implementar conservando ADR-0016 en `proposed`; su aceptación formal por dos personas sigue pendiente antes de integración.

### Organización de commits autorizada para publicación

1. `docs(search): define RF08 map contract and cursor exception` — spec, plan, ADR/índice y deuda propia.
2. `feat(incidents): expose bounded incident map query` — tres DTO públicos, fachada, repositorio y tres clases de tests P2; revisión de Fernando.
3. `feat(search): add geographic incident map endpoint` — servicio, controlador, DTO, cuatro clases de tests, OpenAPI generado y CHANGELOG; revisión de Javier.

La aceptación del ADR, revisión de Fernando/Javier y CI de una futura PR no se marcan como completadas por estas pruebas locales. Project/milestone de #180 siguen pendientes de herramientas autenticadas adecuadas.
