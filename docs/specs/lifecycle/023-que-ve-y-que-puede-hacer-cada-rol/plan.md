# Plan · 023 · Qué ve y qué puede hacer cada rol

Spec: [spec.md](spec.md) · Issue: [#394](https://github.com/josejavigb/urbanpulse-/issues/394)

## Contexto

El servidor pasa a decidir qué datos y qué acciones recibe cada rol, y la web deja de calcularlo. No cambia ningún estado ni ninguna transición.

**Se hace en dos PR**, para revisar aparte lo que no cambia ninguna respuesta:

| PR | Pasos | Issue |
|---|---|---|
| Primera | 1 (limpieza) y 7 (historiales que solo se añaden) | `Refs #394` |
| Segunda | 2 a 6 y 8 a 11: qué ve y qué puede hacer cada rol, y la web | `Closes #394` |

Los pasos conservan su número. El 7 no depende de los pasos 2 a 6. Cada PR actualiza el `CHANGELOG.md` y los documentos de lo que lleva.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| La limpieza va primero, en su propio commit | Se revisa aparte y se ve que no cambia nada |
| El historial de estados sale a `StatusHistoryService` | `StatusChangeService` tiene 332 líneas, y la regla de quién ve qué es lo que más crece |
| La regla del técnico se junta en `TechnicianAssignmentRules`, aparte de la interfaz de `incidents` | Hoy está escrita dos veces en el servidor y otra en la web |
| Cada fallo, con su test antes que el arreglo | El test falla primero y lleva `@Tag("regression")` |
| El contrato se regenera en cada paso que lo cambia | `OpenApiContractTest` no se queda en rojo entre pasos |

## Pasos

```mermaid
flowchart LR
    subgraph P1["Primera PR"]
        A("Fase 1<br/><b>Limpiar</b>") --> D("Fase 4<br/><b>Proteger</b><br/>los historiales")
    end
    subgraph P2["Segunda PR"]
        B("Fase 2<br/><b>Qué ve</b><br/>cada rol") --> C("Fase 3<br/><b>Qué puede hacer</b><br/>cada rol") --> E("Fase 5<br/><b>Web</b>") --> F("Fase 6<br/><b>Documentar</b>")
    end
    D --> B
    classDef paso fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef fin fill:#dcfce7,stroke:#16a34a,color:#14532d
    class A,B,C,D,E paso
    class F fin
```

Los tests de un paso se lanzan así:

```bash
./mvnw -q -Dtest=ActionRulesTest test
cd frontend && npm test -- src/features/lifecycle
```

Para regenerar el contrato: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.

### Fase 1 · Limpiar

#### Paso 1 · Quitar lo repetido

Commit propio. No cambia ninguna respuesta ni ningún evento. Cierra la deuda D-L22.

- Guardar un cambio de estado, contarlo y publicar su evento pasa a `StatusChangeRecorder`. Hoy está escrito tres veces.
- `LifecycleAudit.of` recibe el `StatusChange` guardado, en vez de 12 datos seguidos que se pueden cruzar.
- En `AssignmentService`, sobran `moveToAssigned` y `AssignedIncident`.
- Los comentarios más largos que el código se quedan en una o dos líneas con el porqué.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>StatusChangeRecorder</code> (nuevo), <code>LifecycleAudit</code>, <code>StatusChangeService</code>, <code>AssignmentService</code> y <code>PriorityService</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Los tests de antes pasan. Solo cambia cómo se construyen los servicios y cómo se llama a <code>LifecycleAudit</code>, no lo que comprueban</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>StatusChangeRecorderTest</code> (nuevo), <code>LifecycleAuditTest</code>, <code>StatusChangeServiceTest</code>, <code>AssignmentServiceTest</code>, <code>StatusChangeMetricsIntegrationTest</code></td></tr>
</table>

### Fase 2 · Qué ve cada rol

#### Paso 2 · El nombre del equipo

`UserDirectory.teamNameOf(teamId)`, en `identity`. Vale también para un equipo de baja. Lo revisa @IgnacioUMA.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>UserDirectory</code> y <code>DatabaseUserDirectory</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Equipo activo, de baja, que no existe e id nulo</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>DatabaseUserDirectoryIntegrationTest</code></td></tr>
</table>

#### Paso 3 · El historial de estados

`StatusHistoryService` aplica la tabla de la spec. `ActorLookup` busca a cada persona una vez por página. La incidencia se lee siempre con `findForCurrentUser`, que ya sirve para los cuatro roles.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>StatusHistoryService</code>, <code>ActorLookup</code>, <code>ActorResponse</code> y <code>ActorType</code> (nuevos), <code>StatusChangeService</code>, <code>StatusChangeResponse</code>, <code>IncidentLifecycleController</code> y <code>openapi.json</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 1 a 5, 9 y 10, con la respuesta exacta de cada rol</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>HistoryByRoleIntegrationTest</code> y <code>StatusHistoryServiceTest</code> (nuevos; el segundo recibe los tests del historial que estaban en <code>StatusChangeServiceTest</code>), <code>StatusChangeServiceTest</code>, <code>IncidentLifecycleControllerTest</code>, <code>LifecycleOpenApiErrorsIntegrationTest</code></td></tr>
</table>

#### Paso 4 · Prioridad y asignaciones

El técnico recibe una fila sin paginar. La sugerencia de una incidencia pasa a ser solo del operador. Con todos leyendo por `findForCurrentUser`, `HistoryRoles.readIncident` sobra.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>PriorityService</code>, <code>PriorityChangeResponse</code>, <code>AssignmentService</code>, <code>AssignmentResponse</code>, <code>HistoryRoles</code>, <code>PrioritySuggestionService</code>, <code>PrioritySuggestionResponse</code>, <code>AutoCloseDeadlineService</code>, <code>AutoCloseDeadlineResponse</code>, <code>AssignmentController</code>, <code>PriorityController</code>, <code>PrioritySuggestionController</code> y <code>openapi.json</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 1, 2, 6, 7, 8 y 11. El del <code>pageToken</code> fabricado se escribe primero</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>HistoryByRoleIntegrationTest</code>, <code>TechnicianHistoryScopeIntegrationTest</code>, y los de servicio y controlador de prioridad, asignación, sugerencias y plazos</td></tr>
</table>

### Fase 3 · Qué puede hacer cada rol

#### Paso 5 · 404 fuera del ámbito

Primero, dos tests que fallan: el técnico de otro departamento que empieza una incidencia y recibe 403 o 409, y el que la empezó, dejó el departamento y todavía puede resolverla. El arreglo es leer con `findForCurrentUser` al empezar y al resolver, antes de bloquear la fila.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>StatusChangeService</code>, <code>IncidentLifecycleController</code> (la descripción del 404) y <code>openapi.json</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 15 a 18. Los tests que esperaban 403 fuera del departamento pasan a esperar 404. En <code>AssignmentIntegrationTest</code>, el segundo técnico pasa a ser del departamento, para seguir comprobando el 403</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>TechnicianDepartmentScopeIntegrationTest</code>, <code>AssignmentIntegrationTest</code>, <code>AssignmentConcurrencyIntegrationTest</code>, <code>DesignatedAssignmentIntegrationTest</code>, <code>StatusChangeServiceTest</code></td></tr>
</table>

#### Paso 6 · `ActionRules` y `available-actions`

- `ActionRules.require` lo llaman todas las acciones de estado, con la fila bloqueada. `ActionRules.availableTo` lo llama el endpoint. Los dos usan los mismos métodos privados.
- `TechnicianAssignmentRules` tiene `canStart`, `isWorkingOn` y `canContribute`. `ActionRules` depende solo de ella, y `AssignmentTechnicianIncidentAccess` le delega `canContribute`.
- El cierre por plazo no pasa por `ActionRules`: no lo hace ninguna persona.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>ActionRules</code> y <code>AvailableActionsResponse</code> (nuevos), <code>TechnicianAssignmentRules</code> (nuevo), <code>LifecycleAction</code>, <code>AssignmentTechnicianIncidentAccess</code>, <code>StatusChangeService</code>, <code>AssignmentService</code>, <code>PriorityService</code>, <code>IncidentLifecycleController</code> y <code>openapi.json</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 12 a 14. <code>AvailableActionsIntegrationTest</code> recorre las dos tablas de la spec: ejecuta de verdad cada acción, ofrecida o no, y envía un comentario</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AvailableActionsIntegrationTest</code> y <code>ActionRulesTest</code> (nuevos), <code>LifecycleActionTest</code> (de 9 valores a 10), <code>TechnicianAssignmentRulesTest</code> (nuevo), <code>AssignmentTechnicianIncidentAccessTest</code>, <code>StatusChangeServiceTest</code>, <code>AssignmentServiceTest</code>, <code>IncidentLifecycleControllerTest</code>, <code>LifecycleOpenApiErrorsIntegrationTest</code></td></tr>
</table>

### Fase 4 · Proteger los historiales

#### Paso 7 · Solo se añaden filas

Un trigger por fila rechaza `UPDATE` y `DELETE`, y otro por sentencia rechaza `TRUNCATE`. Cuatro tests cambian cómo preparan o limpian sus datos, sin comprobar menos:

| Test | Hoy | Después |
|---|---|---|
| `StatusChangeIntegrationTest` y `PriorityIntegrationTest` | Cambian la fecha con `UPDATE` para que empate | Insertan las filas ya empatadas |
| `VolumeDataIntegrationTest` | Estropea una fila con `UPDATE` | Desactiva antes el trigger, solo en su copia de la base |
| `TechnicianIncidentJourneyIntegrationTest` | Borra las filas de los dos historiales al terminar | No las borra: su base es propia, y no hay claves ajenas |

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>V&lt;fecha&gt;__lifecycle_make_history_append_only.sql</code> (nuevo), <code>StatusChange</code> y <code>PriorityChange</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterio 19. El test que intenta cambiar, borrar y vaciar se escribe primero</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>HistoryAppendOnlyIntegrationTest</code> (nuevo) y los cuatro de la tabla</td></tr>
</table>

### Fase 5 · Web

#### Paso 8 · Los historiales y la asignación

Los componentes del detalle los revisa @juanjosolerg. Los comentarios se quedan con su etiqueta de hoy, porque siguen llevando `authorId`.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>changeActorLabel.ts</code> (nuevo), <code>IncidentHistory</code>, <code>IncidentPriorityHistory</code>, <code>IncidentDepartment</code>, <code>detailApi.ts</code>, <code>lib/format.ts</code> y <code>AuditLogPage</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 22 y 23</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>changeActorLabel.test.ts</code> (nuevo), <code>IncidentPriorityHistory.test.tsx</code>, <code>IncidentDepartment.test.tsx</code>, <code>IncidentDetailPage.test.tsx</code>, <code>format.test.ts</code>, los tests del cliente de sugerencias y de plazos, y <code>testFixtures.ts</code></td></tr>
</table>

#### Paso 9 · Las acciones

La web pide `available-actions` y conserva solo textos, orden y color. Se borran `availableActions.ts`, `useTechnicianAssignment.ts` y sus tests: lo que comprobaban pasa a `ActionRulesTest` y `AvailableActionsIntegrationTest`.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>useAvailableActions.ts</code> (nuevo), <code>lifecycleApi.ts</code>, <code>StaffActionPanel</code>, <code>IncidentActions</code>, <code>IncidentDetailPage</code> e <code>IncidentIntervention</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 20, 21 y 24. Cambian los casos de <code>IncidentDetailPage.test.tsx</code> que esperaban que cualquier técnico comentara: contradicen el criterio 6 de <code>incidents/011</code></td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>useAvailableActions.test.ts</code> (nuevo), <code>lifecycleApi.test.ts</code>, <code>StaffActionPanel.test.tsx</code>, <code>IncidentActions.test.tsx</code>, <code>IncidentDetailPage.test.tsx</code>, <code>IncidentIntervention.test.tsx</code> e <code>IncidentInterventionPage.test.tsx</code></td></tr>
</table>

#### Paso 10 · Los fallos del panel y de asignar

Tres fallos, cada uno con su test antes del arreglo:

1. Durante un envío, los otros botones siguen activos, y la respuesta cierra otro formulario.
2. Con un 409, la pantalla conserva el estado y los botones antiguos.
3. Si se rechaza el técnico, el equipo o el departamento, la elección y las listas antiguas siguen ahí.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>StaffActionPanel</code>, <code>ReasonForm</code>, <code>ConfirmForm</code>, <code>PriorityForm</code>, <code>AssignForm</code>, <code>ReopenAction</code>, <code>IncidentActions</code> y <code>lifecycleMessages.ts</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Criterios 25 a 27</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>StaffActionPanel.test.tsx</code>, <code>AssignForm.test.tsx</code> y <code>ReopenAction.test.tsx</code></td></tr>
</table>

### Fase 6 · Documentar

#### Paso 11 · Dejar los documentos al día

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680">El <code>README.md</code> de <code>lifecycle</code>, <code>CHANGELOG.md</code>, <code>AGENTS.md</code> (el método de <code>UserDirectory</code> y el rol en los tests) y una nota con fecha en las specs 001, 002, 004, 010, 012, 015, 017 y 018, y en las de <code>frontend</code> 002, 014 y 015</td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680">Los enlaces abren, y las tablas del README dicen lo mismo que la spec</td></tr>
</table>

- [x] Los 11 pasos, hechos.

## Verificación final

- [ ] Suite completa en verde en el CI de cada PR.
- [x] `docs/api/openapi.json` regenerado.
- [x] `workspace.dsl` no cambia: no hay contenedores ni relaciones nuevas entre módulos.
- [x] Prueba a mano con un usuario de cada rol del perfil `dev` en la misma incidencia.
- [x] Cada criterio de aceptación tiene su test:

| Criterio | Test |
|---|---|
| 1, 2 y 6 a 8. Qué ve cada rol | `HistoryByRoleIntegrationTest` |
| 3 a 5. Quién lo hizo | `StatusHistoryServiceTest` |
| 9. El 403 del auditor | `IncidentLifecycleControllerTest` y `LifecycleOpenApiErrorsIntegrationTest` |
| 10. Se sigue guardando | `StatusChangeIntegrationTest`, `PriorityIntegrationTest` |
| 11. Plazos y sugerencias | `AutoCloseDeadlineControllerTest`, `PrioritySuggestionControllerTest` |
| 12 y 13. Las tablas de acciones | `AvailableActionsIntegrationTest` y `ActionRulesTest` |
| 14. Errores del endpoint | `IncidentLifecycleControllerTest` |
| 15 a 17. Fuera del ámbito | `TechnicianDepartmentScopeIntegrationTest`, `DesignatedAssignmentIntegrationTest` |
| 18. Reasignar mientras se empieza | `AssignmentConcurrencyIntegrationTest` |
| 19. Solo se añade | `HistoryAppendOnlyIntegrationTest`, `VolumeDataIntegrationTest` |
| 20, 21 y 24. Acciones en la web | `useAvailableActions.test.ts`, `IncidentDetailPage.test.tsx` |
| 22 y 23. Historiales en la web | `changeActorLabel.test.ts`, `IncidentDetailPage.test.tsx`, `IncidentPriorityHistory.test.tsx`, `IncidentDepartment.test.tsx` |
| 25 a 27. Panel y formularios | `StaffActionPanel.test.tsx`, `ReopenAction.test.tsx`, `AssignForm.test.tsx` |
| 28 y 29. Limpieza | Los tests de antes y `StatusChangeRecorderTest` |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| Un campo nuevo enseña un dato a quien no debe (**seguridad**) | Se escribe lo que sí se envía | El test compara la respuesta entera |
| El botón y el permiso se separan (**mantenibilidad**) | Los dos salen de `ActionRules` | El test recorre las tablas y ejecuta cada acción |
| `canContribute` repite para ciudadano y operador una regla de `incidents` | Un comentario junto al código dice de dónde sale | El test lo compara con un comentario real |
| Leer la incidencia antes de bloquearla deja un estado antiguo (**fiabilidad**) | El bloqueo vuelve a leer la fila (spec [`incidents/007`](../../incidents/007-bloqueos/spec.md)) | El test del criterio 18 |

## Riesgos y notas

- **La segunda PR es grande.** Los commits van por fases para revisarla por partes: `identity` y el detalle van en los suyos.
- **El trigger no impide borrar por ley los datos de una persona**, porque los historiales guardan su id y no su nombre. El motivo es texto libre: si hubiera que borrar uno, haría falta una migración.
