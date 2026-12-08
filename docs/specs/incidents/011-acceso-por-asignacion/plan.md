# Plan · 011 · Acceso por asignación

Spec: [spec.md](spec.md)

Preparación de #192, revisada tras la #293 y la #313. El paso 1 ya está hecho. Los pasos de código dependen de las preguntas abiertas de la spec y de la implementación de la interfaz en `lifecycle` (José). Hasta entonces, P2 prueba con un doble de la interfaz.

## Pasos

### 1. Acordar la matriz y los contratos

- Ficheros: esta spec.
- Prueba y resultado esperado: la matriz y las fachadas de P1, P3 y P4 quedan registradas en "Supuestos".
- Verificar: revisión de Nacho, José y Javi en la #293.
- [x] Hecho. La matriz se revisó tras la #293: se lee lo asignado a alguno de sus departamentos, y aporta quien empezó la incidencia o, antes, el designado. El ámbito del mapa va dentro de `findForMap`, sin tope de lotes y con el `truncated` de `search/008` (revisión de Juanjo en la #313).

### 2. Interfaz de acceso del técnico y su doble

- Ficheros:
  - `src/main/java/com/urbanpulse/backend/incidents/TechnicianIncidentAccess.java` (nuevo): interfaz pública del paquete raíz con tres métodos:
    - `boolean canSee(Long technicianId, Long incidentId)`;
    - `Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds)`, con un lote acotado de como mucho 1.001 ids;
    - `boolean canContribute(Long technicianId, Long incidentId)`.
  - `src/test/java/com/urbanpulse/backend/incidents/FakeTechnicianIncidentAccess.java` (nuevo): doble con asignaciones sintéticas (departamento, técnico que empezó y designado) y pertenencias.
  - Mientras `lifecycle` no la implemente, la aplicación necesita un bean. La opción conservadora es que ningún técnico vea nada (no se amplía el acceso), y queda como deuda.
- Prueba y resultado esperado:
  - `ModularityTests`: `incidents` no depende de `lifecycle`.
  - `FakeTechnicianIncidentAccessTest`: el doble responde según la matriz de la spec.
- Verificar: `.\mvnw.cmd -B '-Dtest=ModularityTests,FakeTechnicianIncidentAccessTest' test`
- [ ] Hecho

### 3. Proteger el detalle

- Ficheros: `IncidentService.java` (`findForCurrentUser`, con la rama de `TECHNICIAN` usando `canSee`), `IncidentServiceTest` e `IncidentApiIntegrationTest`. Los usos internos de `findById`, que no vienen de una petición del usuario, no cambian.
- Prueba y resultado esperado (CA1, CA3 y CA4):
  - `IncidentServiceTest.findForCurrentUser_technicianOutOfScope_throwsNotFound`
  - `IncidentServiceTest.findForCurrentUser_afterReassignment_usesNewAssignment`
  - `IncidentServiceTest.findForCurrentUser_unassignedIncident_isNotVisibleToAnyTechnician`
  - `IncidentApiIntegrationTest.getIncident_twoTechniciansOfDifferentDepartments_onlyOneSeesIt`
  - Los tests existentes del ciudadano, el operador y el administrador no cambian.
- Verificar: `.\mvnw.cmd -B '-Dtest=IncidentServiceTest,IncidentApiIntegrationTest' test`
- [ ] Hecho

### 4. Comentarios, adjuntos y quién aporta

- Ficheros: `AttachmentService.java` y `CommentService.java` (leer y descargar con `canSee`; aportar con `canContribute`), con sus tests de servicio y web.
- Prueba y resultado esperado (CA2, CA4 y CA6):
  - `AttachmentServiceTest.loadContent_technicianOutOfScope_throwsAttachmentNotFound`
  - `AttachmentServiceTest.upload_technicianWhoSeesButCannotContribute_throws403AndStoresNothing`
  - `AttachmentServiceTest.upload_technicianWhoStartedIt_succeeds`
  - `AttachmentServiceTest.upload_designatedTechnicianBeforeStart_succeeds`
  - `CommentServiceTest.add_technicianWhoSeesButCannotContribute_throws403`
  - `AttachmentControllerTest` y `CommentControllerTest`: 404 fuera de ámbito y 403 `FORBIDDEN` al aportar sin poder.
- Verificar: `.\mvnw.cmd -B '-Dtest=AttachmentServiceTest,CommentServiceTest,AttachmentControllerTest,CommentControllerTest,AttachmentIntegrationTest' test`
- [ ] Hecho

### 5. Ámbito del mapa dentro de `findForMap`

- Ficheros:
  - `IncidentService.findForMap`: si el actor es `TECHNICIAN`, lee lotes de `limit + 1` candidatos y los filtra con `visibleAmong` hasta reunir `limit + 1` visibles o hasta que no queden candidatos. Sin tope de lotes.
  - `IncidentRepository.findMapCandidates`: añade un cursor por (`priority_rank`, `created_at`, `id`) para el lote siguiente, con el mismo orden y los mismos filtros.
  - El SQL capturado de C2 (`scripts/volume-data/sql/explain/c2-map-candidates.sql`) y `IncidentQuerySqlCaptureTest` se regeneran si cambia la consulta.
  - Prueba nueva `IncidentMapScopeIntegrationTest`.
- Prueba y resultado esperado (CA5), con el doble de la interfaz y casos separados. En los casos 1 a 5 hay muchos candidatos ajenos repartidos en varios lotes (más de `limit + 1`, antes y entre los visibles en el orden del mapa), y en cada caso se comprueban las filas devueltas (cuáles y en qué orden) y `truncated`:
  1. 0 visibles: lista vacía y `truncated=false`, aunque se recorran todos los lotes.
  2. Menos de `limit` visibles: devuelve todas, en el orden del mapa, y `truncated=false`.
  3. Exactamente `limit` visibles: devuelve las `limit` y `truncated=false`.
  4. `limit + 1` visibles: devuelve las primeras `limit` y `truncated=true`.
  5. Visibles solo en lotes tardíos (todos los lotes anteriores son ajenos): con menos de `limit` visibles, las devuelve todas y `truncated=false`; con `limit + 1`, las primeras `limit` y `truncated=true`.
  6. Además, un punto del mismo ámbito fuera del área y otro que no cumple los filtros no salen.
  7. Dos técnicos de ámbitos distintos consultan la misma área con los mismos filtros. Cada uno recibe solo los puntos de su ámbito.
  8. Tras confirmar una reasignación entre ámbitos, los dos técnicos repiten la consulta. El anterior pierde el punto y el nuevo lo recibe.
  9. Operador y administrador no cambian: el resultado es igual que antes (`IncidentQueryIndexesIntegrationTest` sigue en verde).
  10. Cada llamada a `visibleAmong` recibe como mucho 1.001 ids, y la lectura para en cuanto hay `limit + 1` visibles.
- Verificar:
  - `.\mvnw.cmd -B '-Dtest=IncidentMapScopeIntegrationTest,IncidentQueryIndexesIntegrationTest,IncidentQuerySqlCaptureTest,IncidentMapQueryIntegrationTest,ModularityTests' test`
  - La prueba HTTP del mapa con dos técnicos es de Javi, en `search`, cuando añada `TECHNICIAN` y cierre D-S2.
- [ ] Hecho

### 6. Cierre

- Ficheros:
  - `docs/specs/incidents/deuda-tecnica.md`: D-22 resuelta o actualizada según lo integrado; D-32 con el coste medido; una deuda nueva por el doble de la interfaz mientras `lifecycle` no la implemente.
  - `CHANGELOG.md`.
  - `docs/api/openapi.json` (solo si cambia la descripción de algún 403 o 404).
- Verificar: `.\mvnw.cmd -B verify`, y `.\mvnw.cmd -Dtest=OpenApiContractTest -DupdateSnapshot=true test` si cambia el contrato.
- [ ] Hecho

## Verificación final

- [ ] `.\mvnw.cmd -B verify` en verde, con la evidencia de CA1 a CA6.
- [ ] OpenAPI regenerado si cambia el contrato observable. D-22, D-32 y el CHANGELOG actualizados según lo realmente integrado.
- [ ] `ModularityTests` en verde: `incidents` no depende de `lifecycle`.

## ¿Qué haría fallar esto?

- **Dar acceso con pertenencias vacías o antiguas.** Lo detectan los casos sin departamento y con reasignación.
- **Filtrar en memoria después del límite.** Ocultaría resultados propios y podría revelar la existencia de otros a través de `truncated`. Lo detectan los casos 1, 3 y 5 del paso 5.
- **Que los candidatos ajenos cambien `truncated`.** Lo detectan los casos 1 y 3 del paso 5.
- **Parar antes de tiempo o leer de más.** Lo detectan los casos 5 y 10 del paso 5.

## Riesgos y notas

- La implementación real de la interfaz es de José (`lifecycle`). Hasta entonces, P2 prueba con el doble.
- La regla de aportar usa `assignments.designated_technician_id` de #317; los equipos siguen abiertos (pregunta abierta 1).
- Sin tope, las lecturas crecen con los candidatos ajenos del área. El peor caso se mide con `scripts/volume-data` (pregunta abierta 3 y D-32).
