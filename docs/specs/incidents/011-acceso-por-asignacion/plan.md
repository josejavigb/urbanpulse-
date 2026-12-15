# Plan · 011 · Acceso por asignación

Spec: [spec.md](spec.md)

Rehecho tras #317 (designación de técnico o equipo, `lifecycle/015`), #327 (equipos, `identity/014`) y #333 (`incidents/017`). Cada paso empieza con su test en rojo y deja el proyecto compilando y en verde. La interfaz solo se consulta cuando el actor es `TECHNICIAN` (criterio 8).

## Pasos

### 1. Interfaz `TechnicianIncidentAccess` y bean por defecto que cierra (criterio 7)

- Ficheros:
  - `src/main/java/com/urbanpulse/backend/incidents/TechnicianIncidentAccess.java` (nuevo, API pública del módulo), con Javadoc en español:
    - `boolean canSee(Long technicianId, Long incidentId)`;
    - `Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds)`, con `int MAX_IDS_PER_CALL = 1001`; devuelve un subconjunto de los ids recibidos y lanza `IllegalArgumentException` si recibe más;
    - `boolean canContribute(Long technicianId, Long incidentId)`;
    - el contrato: lee la asignación vigente en cada llamada, sin caché, y si falla lanza la excepción, nunca responde "sin ámbito" ni "todo".
  - `src/main/java/com/urbanpulse/backend/incidents/domain/ClosedTechnicianIncidentAccess.java` (nuevo): `false`, conjunto vacío y `false`, y valida el tope de ids.
  - `src/main/java/com/urbanpulse/backend/incidents/config/IncidentsConfiguration.java`: `@Bean @Fallback TechnicianIncidentAccess`. Se usa solo si no hay otro bean, sea cual sea el orden de registro. `@ConditionalOnMissingBean` no es fiable fuera de una autoconfiguración.
- Test (rojo: no compila):
  - `ClosedTechnicianIncidentAccessTest`: no ve nada, no aporta nada, y 1.002 ids lanzan `IllegalArgumentException`.
  - `TechnicianIncidentAccessFallbackTest` (`ApplicationContextRunner`): sin otro bean, se inyecta el que cierra; con otro bean (como el de `lifecycle`), se inyecta ese, sin ambigüedad.
  - `ModularityTests` en verde.
- Verificar: `.\mvnw.cmd -B '-Dtest=ClosedTechnicianIncidentAccessTest,TechnicianIncidentAccessFallbackTest,ModularityTests' test`
- Después: push y PR en borrador para que José implemente `lifecycle` contra la interfaz.
- [x] Hecho. `ClosedTechnicianIncidentAccessTest` (4), `TechnicianIncidentAccessFallbackTest` (3: sin otro bean, y con otro registrado antes y después) y `ModularityTests` (2) en verde; `IncidentMapQueryIntegrationTest` (11) confirma que la aplicación arranca con el bean nuevo.

### 2. Leer: detalle, listados de comentarios y adjuntos, y descarga (criterios 1, 2, 3 y 8)

- Ficheros: `IncidentService.java`. En `checkAccess`, si el rol es `TECHNICIAN`, `canSee` y si no, 404 `INCIDENT_NOT_FOUND` con el mismo log que al ciudadano. La rama del técnico va antes que la de la autoría: para `TECHNICIAN` decide solo el ámbito (decisión del 2026-12-12 en la spec). Test añadido: `findForCurrentUser_technicianAuthorOutOfScope_throwsNotFound`. Los demás roles siguen igual que hoy, sin llamar a la interfaz.
- Tests (primero en rojo):
  - `IncidentServiceTest`:
    - `findForCurrentUser_technicianOutOfScope_throwsNotFound`
    - `findForCurrentUser_technicianInScope_returnsIncident`
    - `findForCurrentUser_accessChangesBetweenRequests_usesLatestAnswer` (criterio 3, sin caché)
    - `findForCurrentUser_nonTechnicianRoles_neverAskTechnicianAccess` (criterio 8)
  - `IncidentApiIntegrationTest.getIncident_twoTechnicians_onlyTheOneInScopeSeesIt`: 200 y 404 `INCIDENT_NOT_FOUND` (criterio 1).
  - `CommentIntegrationTest` y `AttachmentIntegrationTest`: listar fuera de ámbito da 404 `INCIDENT_NOT_FOUND`, y descargar, 404 `ATTACHMENT_NOT_FOUND`, sin tocar el almacén (criterio 2).
  - La interfaz se simula con `@MockitoBean TechnicianIncidentAccess`. Departamentos múltiples o vacíos, equipos y reasignaciones reales los prueba la PR de José. Aquí se prueba que `incidents` obedece la respuesta de cada petición.
- Tests de otros bloques: con el bean que cierra, cualquier test que actúe como `TECHNICIAN` sobre detalle, comentarios o adjuntos daría 404. Se adaptan simulando `TechnicianIncidentAccess` con acceso, sin quitar aserciones, y se apunta aquí cuáles son.
- Verificar: `.\mvnw.cmd -B '-Dtest=IncidentServiceTest,IncidentApiIntegrationTest,CommentIntegrationTest,AttachmentIntegrationTest,IncidentListIntegrationTest' test` y después `.\mvnw.cmd -B verify`, para encontrar los tests de otros bloques.
- [x] Hecho.
  - Tests nuevos:
    - `IncidentServiceTest`: `technicianOutOfScope_throwsNotFoundAndLogsDenial`, `technicianInScope_returnsIncident`, `technicianAuthorOutOfScope_throwsNotFound`, `accessChangesBetweenRequests_usesLatestAnswer` y `nonTechnicianRoles_neverAskTechnicianAccess` (CITIZEN, OPERATOR, ADMIN y AUDITOR).
    - `IncidentApiIntegrationTest.getIncident_twoTechnicians_onlyTheOneInScopeSeesIt`.
    - `CommentIntegrationTest.addAndList_asTechnicianOutOfScope_return404LikeMissingAndSaveNothing`.
    - `AttachmentIntegrationTest.uploadListAndDownload_asTechnicianOutOfScope_return404LikeMissingAndStoreNothing`.
  - Los unitarios estuvieron en rojo antes del cambio. Los de integración se escribieron con el cambio ya hecho.
  - Tests existentes adaptados, todos de `incidents`, sin quitar aserciones:
    - `IncidentServiceTest` e `IncidentMapFacadeTest`: el constructor recibe la interfaz.
    - `IncidentServiceTest`: los casos con `TECHNICIAN` (`staffOnOthersIncident` y `operatorOrTechnicianOnOthersIncident`) simulan el ámbito.
    - `IncidentServiceTest.findForContribution_ownerRequiresWriteRole`: `never().currentUserRoles()` pasa a `verifyNoInteractions(technicianAccess)`. Para que la autoría no cuente para el técnico (decisión del 2026-12-12), el rol se lee antes que la autoría. Se mantiene la comprobación del rol del autor (`requireAnyRole`).
    - `CommentIntegrationTest`, `AttachmentIntegrationTest` e `IncidentListIntegrationTest`: el helper `as()` da ámbito y permiso al técnico. Los casos fuera de ámbito lo cambian.
    - `AttachmentUploadIntegrationTest.getUpload_asStaffWhoUploaded_returnsOwnOperationWithoutWriting`: el técnico que sube tiene ámbito y permiso.
  - Tests de otros bloques: ninguno ha fallado con el bean que cierra (`verify` completo).

### 3. Aportar (criterios 2, 6 y 8)

- Ficheros: `IncidentService.checkAccess` con `contribution = true` para `TECHNICIAN`:
  - si no la ve, 404 `INCIDENT_NOT_FOUND`;
  - si la ve pero `canContribute` es falso, 403 `FORBIDDEN` (`identity.ForbiddenException`);
  - si no, pasa.

  La regla del autor de la 017 (`CITIZEN`) no cambia. `CommentService.add` y `AttachmentService.prepare` ya comprueban antes de escribir.
- Tests (primero en rojo):
  - `IncidentServiceTest`:
    - `findForContribution_technicianOutOfScope_throwsNotFoundWithoutAskingContribute`
    - `findForContribution_technicianSeesButCannotContribute_throwsForbidden`
    - `findForContribution_technicianCanContribute_returnsIncident`
  - `CommentIntegrationTest.add_technicianSeesButCannotContribute_returns403AndStoresNothing` (cero filas).
  - `AttachmentIntegrationTest.upload_technicianSeesButCannotContribute_returns403AndStoresNothing` (ni filas ni fichero), con y sin clave de idempotencia.
  - Los tests de la 008 y la 017 (ADMIN 403, ciudadano 404, autor con rol de solo lectura 403) siguen sin cambios (criterio 8).
- Verificar: `.\mvnw.cmd -B '-Dtest=IncidentServiceTest,CommentIntegrationTest,AttachmentIntegrationTest,AttachmentUploadIntegrationTest' test`
- [x] Hecho.
  - Tests nuevos (6), de los que 5 fallaron antes del cambio; `technicianOutOfScope_throwsNotFoundWithoutAskingContribute` ya pasaba con el paso 2:
    - `IncidentServiceTest`: `technicianOutOfScope_throwsNotFoundWithoutAskingContribute`, `technicianSeesButCannotContribute_throwsForbiddenWithoutLog`, `technicianCanContribute_returnsIncident` y `technicianAuthorWhoCannotContribute_throwsForbidden`.
    - `CommentIntegrationTest.add_asTechnicianWhoSeesButCannotContribute_returns403AndSavesNothing`.
    - `AttachmentIntegrationTest.upload_asTechnicianWhoSeesButCannotContribute_returns403AndStoresNothing`, con y sin `Idempotency-Key`.
  - `.\mvnw.cmd -B verify`: 2385 tests, 0 fallos, 0 errores, 0 omitidos.

### 4. Mapa por lotes: consulta con cursor

- Ficheros:
  - `IncidentRepository.findMapCandidates`: añade `hasCursor`, `afterPriorityRank`, `afterCreatedAt` y `afterId`, con la misma condición que `findStaffCandidates`. El orden y los filtros no cambian.
  - `IncidentService.findForMap`, para operador y administrador: la misma llamada con `hasCursor = false`.
  - `scripts/volume-data/sql/explain/c2-map-candidates.sql`: regenerado con `IncidentQuerySqlCaptureTest` (`-DupdateSnapshot=true`), revisando el diff.
- Tests: `IncidentMapQueryIntegrationTest.findForMap_cursor_continuesInMapOrderWithoutGapsOrRepeats` (en rojo antes del cambio). `IncidentQueryIndexesIntegrationTest` sigue en verde: mismos resultados y orden para el personal.
- Verificar:
  - `.\mvnw.cmd -B '-Dtest=IncidentQuerySqlCaptureTest' '-DupdateSnapshot=true' test`
  - `.\mvnw.cmd -B '-Dtest=IncidentMapQueryIntegrationTest,IncidentQueryIndexesIntegrationTest,IncidentQuerySqlCaptureTest,IncidentMapFacadeTest' test`
  - `node --test 'scripts/volume-data/**/*.test.mjs'`
- [x] Hecho.
  - `IncidentMapQueryIntegrationTest.findMapCandidates_cursor_continuesInMapOrderWithoutGapsOrRepeats` falló antes del cambio. Usa lotes de 2 con empates de prioridad y de fecha en los bordes, y prioridad nula.
  - `c2-map-candidates.sql` regenerado: solo añade la condición del cursor, y los parámetros pasan de 20 a 26.
  - `IncidentQuerySqlCaptureTest` comprueba que el SQL es el mismo con el cursor activo y apagado.
  - `scripts/volume-data/lib/queries.mjs` (`mapParams`) pasa el cursor apagado. `queries.test.mjs`, que compara el número de parámetros con el SQL, falló antes de ajustarlo.
  - Tests existentes adaptados a la firma nueva, con el cursor apagado: `IncidentQueryIndexesIntegrationTest` (mismos resultados y orden para el personal) e `IncidentMapFacadeTest`.
  - Resultado: 41 tests de Java y 94 de `scripts/volume-data` en verde. En Windows, `node --test` necesita los ficheros (`scripts/volume-data/lib/*.test.mjs scripts/volume-data/*.test.mjs`) en lugar del glob entrecomillado.

### 5. Ámbito del técnico en `findForMap` (criterio 5)

- Ficheros: `IncidentService.findForMap`. Si el rol es `TECHNICIAN`:
  - lee lotes de `limit + 1` candidatos (como mucho 1.001) con el cursor del último de cada lote;
  - se queda, en orden, con los que devuelve `visibleAmong`;
  - para al reunir `limit + 1` visibles o cuando un lote viene incompleto;
  - devuelve `items` = las primeras `limit` visibles y `truncated = visibles > limit`. No hay tope de lotes.

  Los demás roles, igual que en el paso 4. `IncidentMapQueryIntegrationTest` pasa a simular `CurrentUserService` como OPERATOR, porque `findForMap` ahora lee el rol.
- Test nuevo `IncidentMapScopeIntegrationTest` (Testcontainers, con `CurrentUserService` como TECHNICIAN y `visibleAmong` respondiendo con un conjunto fijo). Usa un `limit` pequeño y muchos candidatos ajenos repartidos en varios lotes, antes y entre los visibles. En cada caso comprueba qué filas salen, en qué orden y `truncated`:
  1. 0 visibles: vacío y `false`, tras recorrer todos los lotes.
  2. Menos de `limit` visibles: todas, en orden, y `false`.
  3. Exactamente `limit`: todas y `false`.
  4. `limit + 1`: las primeras `limit` y `true`.
  5. Visibles solo en lotes tardíos: con menos de `limit` sale `false`, y con `limit + 1`, `true`.
  6. Un punto visible fuera del área y otro que no cumple los filtros no salen.
  7. Dos técnicos con conjuntos distintos, misma área y mismos filtros: cada uno recibe solo lo suyo.
  8. Cambia la respuesta de `visibleAmong` entre dos consultas (reasignación): el anterior pierde el punto y el nuevo lo recibe.
  9. Cada llamada a `visibleAmong` recibe como mucho 1.001 ids (con `limit = 1000`), y no hay más lecturas tras reunir `limit + 1`.
  10. Operador y administrador no llaman a la interfaz y obtienen lo mismo que antes.
- Verificar: `.\mvnw.cmd -B '-Dtest=IncidentMapScopeIntegrationTest,IncidentMapQueryIntegrationTest,IncidentMapFacadeTest,ModularityTests' test`
- [x] Hecho.
  - `IncidentMapScopeIntegrationTest`: 11 casos, con `limit = 3` (lotes de 4) y `limit = 1000` (lotes de 1.001). Los 8 casos del técnico fallaron antes del cambio. El de fuera del área y filtros, y los de operador y administrador, ya pasaban.
  - Casos con comprobaciones extra:
    - el caso 1 comprueba que se recorren todos los lotes (`[4, 4, 2]`);
    - el caso 4 comprueba que la lectura para al reunir `limit + 1` (`[4, 4, 4]` de 15 candidatos);
    - el caso 9 comprueba `[1001, 1001, 498]` sin visibles y una sola llamada con todos visibles.
  - Tests existentes adaptados:
    - `IncidentMapQueryIntegrationTest`: simula `CurrentUserService` como OPERATOR, porque `findForMap` lee el rol y fuera de una petición daría 401.
    - `IncidentMapFacadeTest`: `verifyNoInteractions(identity, events)` pasa a `verify(identity).currentUserRoles()` + `verifyNoMoreInteractions(identity)` + `verifyNoInteractions(events, access)`. Ahora hay que leer el rol, y se comprueba que no se lee nada más de la sesión.
  - Resultado: 31 tests en verde, con `ModularityTests`.

### 6. Medir el coste del peor caso (D-32, pregunta abierta 2)

- Ficheros: `scripts/volume-data/map-scope-cost.mjs` (nuevo, mínimo), que reutiliza `lib/psql.mjs` y `lib/explain.mjs`. Con la plantilla restaurada (`volume.mjs restore <N>`):
  - elige el técnico con menos incidencias visibles en la caja más grande admitida (0,5°);
  - recorre la consulta C2 con cursor por lotes de 501 y de 1.001 hasta reunir `limit + 1` visibles o agotar los candidatos;
  - simula `visibleAmong` con la consulta equivalente sobre `assignments` y `user_departments`;
  - mide lotes, filas leídas y tiempo, con la mediana de tres.

  El resultado va a la spec ("Coste") y a la fila D-32.
- Tamaños: 2.000 (demo) y 100.000.
- Verificar: `node scripts/volume-data/map-scope-cost.mjs --size 100000`. La semántica ya la prueba el paso 5, así que este paso solo mide.
- Si el coste no es aceptable, **no se cambia el diseño**: se para y se pregunta a Fernando.
- [x] Hecho, con una decisión pendiente.
  - Plantillas de 2.000 y 100.000 regeneradas con la versión 2 del script: las que había eran de la versión 1 y tenían el esquema de noviembre.
  - `scripts/volume-data/map-scope-cost.mjs` reutiliza `restore`, `psql`, el SQL capturado de C2 y el formato de `explain.mjs` (exporta `mapParams`, `CITY_BOX`, `OPEN_STATUSES` y `MARKER`). `map-scope-cost.test.mjs` prueba cuántos lotes se leen.
  - Resultado en la spec ("Coste") y en D-32. Con 100.000 y `limit = 500`, el peor caso tarda unos 950 ms de servidor y supera el p95 del mapa (800 ms), porque el cursor se aplica como filtro y no como condición del índice.
  - El diseño no se ha cambiado: es la pregunta abierta 2 de la spec, para Fernando.
  - **Decisión (2026-12-12): comparación de filas.** `findMapCandidates` usa `(i.priorityRank, i.createdAt, i.id) > (…)`, que es índice y no filtro.
    - `c2-map-candidates.sql` regenerado: pasa a 24 parámetros, y `mapParams` se ajusta.
    - Medido de nuevo: con 100.000 y `limit = 500`, el total baja de 953 ms a 152 ms. El lote 41 baja de 37 ms a 1 ms, con 0 filas descartadas.
    - El plan del operador no cambia.
    - Siguen en verde 62 tests de Java (cursor, ámbito del mapa, índices, captura del SQL, fachada y HTTP del mapa) y los 96 de `scripts/volume-data`.
  - La primera lectura del operador no cambia: sigue siendo un Index Scan de 1,3 ms en plan `custom`.

### 7. `search`: el técnico entra en el mapa (paso declarado; lo revisa Javier-Hernando)

- Ficheros:
  - `search/IncidentMapService.java`: `requireAnyRole(Role.OPERATOR, Role.ADMIN, Role.TECHNICIAN)`.
  - `IncidentMapAuthenticatedHttpTest`: `TECHNICIAN` sale del caso parametrizado de 403, que sigue cubriendo `CITIZEN`, y se añaden `AUDITOR` y un caso nuevo `search_technician_isAllowed` (200).
  - `IncidentMapServiceTest`: el técnico pasa la comprobación y se llama a `findForMap`.
  - `docs/specs/search/deuda-tecnica.md`: D-S2 pasa a `Cerrada (spec incidents/011, #192): …`.
- La prueba HTTP del mapa con dos técnicos y la pantalla (`frontend/018`, #304) siguen siendo de Javi.
- Verificar: `.\mvnw.cmd -B '-Dtest=IncidentMapAuthenticatedHttpTest,IncidentMapServiceTest,IncidentMapOpenApiContractTest' test`
- [x] Hecho, pendiente de la revisión de Javier-Hernando.
  - Fallaron antes del cambio:
    - `IncidentMapServiceTest.search_requiresOperatorAdminOrTechnician`, que es nuevo;
    - `IncidentMapServiceTest.search_unauthorized_checksRoleBeforeP2OrCatalog`, que simula el 403 con los tres roles;
    - `IncidentMapAuthenticatedHttpTest.search_technician_returns200WithoutPointsOutsideItsScope`, que es nuevo: un punto sin asignación no sale.
  - El 403 parametrizado pasa de `CITIZEN`, `TECHNICIAN` a `CITIZEN`, `AUDITOR`.
  - La descripción del endpoint (`IncidentMapController`) añade el técnico. `docs/api/openapi.json` está regenerado y solo cambia esa descripción.
  - D-S2 queda cerrada en `docs/specs/search/deuda-tecnica.md`.
  - Resultado: 68 tests en verde, con `OpenApiContractTest`.

### 8. Deuda

- `docs/specs/incidents/deuda-tecnica.md`:
  - **D-33 (nueva):** hasta la PR de `lifecycle`, `TechnicianIncidentAccess` solo tiene el bean por defecto que cierra, y las pruebas de `incidents` usan un doble. Se resuelve con la PR de José.
  - **D-22:** sigue abierta. El ámbito ya está en el código; falta validarlo con datos reales tras la PR de José.
  - **D-32:** con el coste medido en el paso 6.
- [x] Hecho. D-33 nueva (bean por defecto que cierra y dobles en las pruebas). En D-22 se rellena "Se resuelve con", y sigue abierta hasta validarla con datos reales. D-32 se actualizó con la medición en el paso 6.

### 9. Cierre

- `CHANGELOG.md`: entrada en `[Unreleased]`.
- `.\mvnw.cmd -B verify`.
- `OpenApiContractTest`: se regenera con `-DupdateSnapshot=true` solo si cambia el contrato. Las rutas y los DTO no cambian.
- Subagente `spec-verifier` con `docs/specs/incidents/011-acceso-por-asignacion/spec.md`, y `/code-review` sobre el diff.
- La spec pasa a `estado: implementada`.
- [x] Hecho, salvo el estado de la spec.
  - CHANGELOG: entrada en `[Unreleased]` → Changed.
  - `.\mvnw.cmd -B verify`: 2399 tests, 0 fallos, 0 errores, 0 omitidos.
  - `OpenApiContractTest`: regenerado en el paso 7, porque cambió la descripción del mapa.
  - `spec-verifier`: sin hallazgos críticos. Se corrigió después:
    - dos tests nuevos en `IncidentServiceTest`, que pasan también sin el cambio: `contributeChangesBetweenRequests_usesLatestAnswer` (criterio 6) y `readAndContribute_nonTechnicianOnOthersIncident_neverAskTechnicianAccess` (criterio 8). Resultado: 61 tests en verde;
    - la nota en `search/008`;
    - la autoría del paso de `search` en la spec;
    - el aviso de los historiales de `lifecycle` en la spec y en D-22;
    - el recuento del paso 3.
  - `/code-review` (dos ejes) sin violaciones duras ni incumplimientos de la spec. Se corrigió:
    - un punto podía salir dos veces si su prioridad cambiaba entre dos lotes, porque los lotes no comparten instantánea. Lo reproduce `IncidentMapScopeIntegrationTest.findForMap_priorityLoweredBetweenBatches_returnsEachPointOnce` (`@Tag("regression")`), que falló antes de corregirlo. `findForMap` lleva la cuenta de los ids ya vistos;
    - `MAX_IDS_PER_CALL` se deriva de `IncidentMapCriteria.MAX_LIMIT + 1`.
  - Olores menores que no se tocan: el `deny` repetido en `checkAccess`, la regla de visibilidad escrita tres veces en el script de medición y dos nombres de test algo largos.
  - La spec está `aprobada` y pasa a `implementada` al fusionar la PR.

### 10. `lifecycle`: implementar la interfaz (paso de José, dentro de la misma PR, Refs #192)

Paso de `lifecycle`. Empezó como una segunda PR encima de la rama de la primera y, a petición de José (#346 y #192, 2026-12-15), va dentro de la misma PR. Toca `lifecycle`, que es de José, y lo declara para que lo revise:

- Ficheros nuevos en `lifecycle`:
  - `AssignmentTechnicianIncidentAccess.java`: el bean que implementa `TechnicianIncidentAccess`, privado del paquete, con `@Component` (sustituye al `@Fallback` de `incidents`). `canSee` es `visibleAmong` con un id. `visibleAmong` lee los departamentos del técnico (`UserDirectory.departmentIdsOf`) y, en una sola consulta, las asignaciones vigentes del lote. `canContribute` lee la asignación vigente, exige el departamento y aplica la regla del criterio 6, con `UserDirectory.memberIdsOf` para los equipos.
- Ficheros que cambian en `lifecycle`:
  - `domain/AssignmentRepository.java`: `findActiveIncidentIdsIn(incidentIds, departmentIds)`, la misma regla que `findActiveIncidentIdsByDepartmentId`, por lotes.
  - `HistoryRoles.java`: `readIncident`, que lee la incidencia por `findForCurrentUser` si el actor es `TECHNICIAN` y por `findById` si no.
  - `StatusChangeService.history`, `AssignmentService.history`, `PriorityService.history` y `PrioritySuggestionService.forIncident`: leen con `HistoryRoles.readIncident`. Operador, administrador y ciudadano no cambian.
- Sin cambios: rutas, DTO, esquema, `OpenApiContractTest`, `identity`, `search` y `incidents`.
- Tests (primero en rojo cuando el cambio era de comportamiento):
  - `AssignmentTechnicianIncidentAccessTest` (unitario): nulos, tope de 1.001 ids, fallos de las consultas que suben y orden de las comprobaciones.
  - `TechnicianIncidentAccessIntegrationTest` (Testcontainers): reasignación con la sesión abierta, técnico que sale del departamento, del equipo o que entra en él, designado, equipo, solo departamento, empezada, reabierta sin reasignar, reasignada en curso, ids inexistentes, sin N+1 y la bandeja (`incidentIdsAssignedTo`) frente a `visibleAmong` con los mismos datos.
  - `TechnicianHistoryScopeIntegrationTest` (HTTP): las cuatro lecturas dan 404 al técnico fuera de ámbito o sin asignación y 200 dentro, y al operador y al administrador siempre.
  - `TechnicianIncidentAccessWiringTest` (contexto completo): el bean inyectado es el de `lifecycle` y no el que cierra por defecto.
  - `TechnicianIncidentAccessHttpIntegrationTest` (HTTP, sin doble de la interfaz): detalle, listado y alta de comentarios con un técnico fuera de ámbito (404), uno que la ve sin ser el designado (200 al leer, 403 al aportar, sin filas) y el designado (201); y una reasignación con las sesiones abiertas.
  - `StatusChangeServiceTest`: el caso parametrizado del historial de estados con `TECHNICIAN` pedía que el técnico leyera sin ámbito, que es justo lo que cambia. Se separa en `history_asOperatorOrAdmin_…`, con las mismas aserciones, y dos casos del técnico (en y fuera de su ámbito).
- Verificar: `.\mvnw.cmd -B '-Dtest=AssignmentTechnicianIncidentAccessTest,TechnicianIncidentAccessIntegrationTest,TechnicianHistoryScopeIntegrationTest,TechnicianIncidentAccessWiringTest,StatusChangeServiceTest,ModularityTests' test` y después `.\mvnw.cmd -B verify`.
- D-22 y D-33 pasan a `Cerrada`, con el matiz de que el mapa, los adjuntos y la descarga siguen probados con un doble de la interfaz.
- [x] Hecho.
  - Resultado: `.\mvnw.cmd -B verify`, 2597 tests, 0 fallos, 0 errores, 0 omitidos, con `ModularityTests` y `OpenApiContractTest`. El contrato no cambia.
  - Primera pasada de `verify`: fallaron tres tests existentes de `lifecycle` (`AssignmentIntegrationTest`, `PriorityIntegrationTest` y `PrioritySuggestionIntegrationTest`) que leían como `TECHNICIAN` sin ámbito. Se les da al técnico un departamento con la incidencia asignada, sin quitar aserciones.
  - `spec-verifier`: sin hallazgos críticos. Se corrigió después el test HTTP de extremo a extremo con el bean real, el texto de D-22 y los párrafos de la spec que describían los historiales como pendientes.
  - Sin cubrir de extremo a extremo con el bean real: el mapa, los adjuntos y la descarga.
  - Medición de `visibleAmong` con 1.001 ids (2026-12-15): `scripts/volume-data/visible-among-cost.mjs`, con su test y el SQL capturado por `AssignmentQuerySqlCaptureTest`. Usa índice, de 5,2 a 6,4 ms por llamada con 1.001 ids y de 3,2 a 4,4 con 501 (`--batch 501`). Resultado en la spec ("Coste") y en D-32.

## Verificación final

- [x] `.\mvnw.cmd -B verify` en verde (2405 tests, tras el `/code-review`), con la tabla criterio → test de `spec-verifier`. Los criterios 3 y 6 los cubría aquí `incidents` con dobles; la regla real la prueba la PR de `lifecycle` (paso 10, D-33), con asignaciones, departamentos y equipos reales.
- [x] `ModularityTests` en verde: `incidents` no depende de `lifecycle`.
- [x] Tests de otros bloques: solo los de `search` del paso 7, que es un paso declarado. Con el bean que cierra no ha fallado ninguno más.

## ¿Qué haría fallar esto?

- **Abrir por defecto.** El paso 1 prueba que el bean por defecto cierra y que el de `lifecycle` lo sustituye.
- **Filtrar después del límite.** Ocultaría filas propias y revelaría otras a través de `truncated`. Lo detectan los casos 1, 3 y 5 del paso 5.
- **Que los candidatos ajenos cambien `truncated`, parar antes de tiempo o leer de más.** Casos 1, 3, 5 y 9.
- **Cachear el ámbito.** Paso 2 (`accessChangesBetweenRequests`) y caso 8 del paso 5.
- **Cambiar la matriz de otros roles.** Los tests de la 008 y la 017, y `nonTechnicianRoles_neverAsk…`.

## Riesgos y notas

- **No se fusiona sin el paso 10.** Con solo el bean que cierra, los técnicos dejan de ver incidencias. Desde 2026-12-15 todo va en la misma PR.
- La pregunta abierta 1 (ADR-0019, IgnacioUMA) sigue abierta y no bloquea el paso 1.
- Técnico autor y estado de una subida: resueltos el 2026-12-12 (ver la spec). El estado de una subida no cambia.
- Los datos de la demo con aportes de técnicos dependen del ámbito del técnico. Pendiente de comprobar con la demo antes de fusionar.
- La pantalla del mapa para el técnico (`frontend/018`) es de Javi y queda fuera de esta spec.
