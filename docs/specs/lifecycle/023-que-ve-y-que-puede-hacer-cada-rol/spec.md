---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF09, RF10, RF11, RF12]
autor: Jose Javier
fecha: 2026-12-26
---

# 023 · Qué ve y qué puede hacer cada rol

Issue: [#394](https://github.com/josejavigb/urbanpulse-/issues/394)

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) cambia las dos tablas de acciones. Además, el técnico ve una rechazada si se rechazó ya asignada a su departamento.

> **Nota (2026-12-29):** la spec [`lifecycle/029`](../029-avisar-a-todos-los-reportantes/spec.md) cambia los historiales y las acciones del ciudadano, que salen de la incidencia de su reporte. `REPORTER` es cualquier cambio hecho por un ciudadano que no es quien mira, y otro ciudadano no recibe su motivo.

## Objetivo

Que el servidor decida qué ve y qué puede hacer cada persona en una incidencia. La web solo lo pinta.

Hoy pasan dos cosas:

- **Sobran datos.** El historial es igual para todos. Al navegador del ciudadano le llegan el id de cada empleado y los motivos internos de cada asignación.
- **Las reglas están copiadas en la web.** Por eso el técnico ve formularios de comentario y archivo que el servidor siempre le rechaza.

## Requisitos funcionales

| Requisito | Cómo se cumple aquí |
|---|---|
| RF02 | Cada rol recibe solo los datos y las acciones que le tocan |
| RF09 y RF12 | El historial de estados dice quién y por qué, según quien mira |
| RF10 | Se ve si la prioridad actual fue sugerida |
| RF11 | Se ve a quién está asignada, por su nombre |

## Alcance

- Incluye:
  - Los tres historiales (estados, prioridad y asignaciones) según el rol, sin ids de personas.
  - `GET /api/v1/incidents/{id}/available-actions`, y la web pintando lo que responde.
  - 404 al técnico que actúa fuera de sus departamentos.
  - Que la base de datos impida modificar los historiales de estado y de prioridad.
  - Que el panel de acciones y el formulario de asignar no conserven datos antiguos.
  - Quitar código repetido de `lifecycle`.
- Fuera de alcance:
  - Cambiar los estados, las transiciones o quién hace cada acción.
  - Los avisos y el correo.
  - Los comentarios y los adjuntos, que son de `incidents` y siguen llevando el id de su autor.
  - `IncidentResponse`, que comparten la API y los módulos y lleva `reporterId`.

## Qué ve cada rol

Cada rol recibe lo que necesita para su trabajo y nada más (**mínimo privilegio**).

| Dato | Ciudadano (la suya) | Técnico (sus departamentos) | Operador | Administrador |
|---|---|---|---|---|
| Estado y prioridad actuales | Sí | Sí | Sí | Sí |
| Qué cambió de estado y cuándo, con la hora | Sí | Sí | Sí | Sí |
| Quién lo hizo | "Tú", "El personal" o "El sistema" | El nombre, solo al asignar, empezar y resolver | Nombre y rol | Nombre y rol |
| A quién está asignada ahora, por su nombre | No | Sí | Sí | Sí |
| Asignaciones anteriores | No | Solo lo que cuenta el historial de estados | Sí | Sí |
| Último cambio de prioridad: motivo y si fue sugerida | No | Sí, sin el nombre de quien lo hizo | Sí | Sí |
| Cambios de prioridad anteriores | No | No | Sí | Sí |
| Prioridad sugerida para esta incidencia | No | No | Sí | No |

El auditor no entra en el detalle. Al ciudadano, el personal lo ve como "Persona que reportó"; su nombre solo está en la auditoría.

**El historial de estados, cambio a cambio.** Operador y administrador ven todos los nombres y motivos.

| Cambio | Motivo, al ciudadano | Motivo, al técnico | Nombre, al técnico |
|---|---|---|---|
| Pedir información | Sí | Sí | No |
| Validar | No | No | No |
| Rechazar | Sí | Sí | No |
| Asignar y reasignar | No | Sí: son sus instrucciones | Sí |
| Empezar | No lleva | No lleva | Sí |
| Resolver | Sí | Sí | Sí |
| Cerrar, confirmar y cierre por plazo | Sí, si lo hay | Sí, si lo hay | No |
| Reabrir | Sí | Sí | No |

## Qué puede hacer cada rol

Es la respuesta de `available-actions` con las reglas de hoy. "Aporta" quiere decir que puede comentar y adjuntar (`canContribute`).

**Ciudadano (la suya), operador y administrador**

| Estado | Ciudadano | Operador | Administrador |
|---|---|---|---|
| `REPORTED` | Ninguna · aporta | `VALIDATE`, `REJECT`, `REQUEST_INFO`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `VALIDATED` | Ninguna · aporta | `REJECT`, `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `ASSIGNED` | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `IN_PROGRESS` | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `RESOLVED` | `REOPEN`, `CONFIRM` · aporta | `CLOSE`, `REOPEN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `REOPENED` | Ninguna · aporta | `ASSIGN`, `SET_PRIORITY` · aporta | Ninguna · no aporta |
| `REJECTED` | Ninguna · no aporta | Ninguna · no aporta | Ninguna · no aporta |
| `CLOSED` | Ninguna · no aporta | Ninguna · no aporta | Ninguna · no aporta |

**Técnico.** Depende también de la asignación activa:

| Estado | Asignación activa | Acciones | Aporta |
|---|---|---|---|
| `REPORTED`, `VALIDATED` o `REJECTED` | No tiene | 404 | 404 |
| `ASSIGNED` | A su departamento, sin elegir a nadie | `START` | No |
| `ASSIGNED` | A él o a su equipo | `START` | Sí |
| `ASSIGNED` | A otro técnico o equipo de su departamento | Ninguna | No |
| `IN_PROGRESS` | La empezó él | `RESOLVE` | Sí |
| `IN_PROGRESS` | La empezó otro | Ninguna | No |
| `RESOLVED` o `REOPENED` | La empezó él | Ninguna | Sí |
| `RESOLVED` o `REOPENED` | La empezó otro | Ninguna | No |
| `CLOSED` | Cualquiera de su departamento | Ninguna | No |
| Cualquiera | De un departamento que no es suyo, aunque la empezara él | 404 | 404 |

El ciudadano que pide una ajena y el auditor reciben 404, como en el detalle.

## Decisiones de diseño

1. **Se escribe lo que sí se envía a cada rol**, no lo que se oculta. Un cambio a un estado nuevo nace sin nombre ni motivo para ciudadano y técnico hasta que se decide.
2. **Ninguna respuesta de estados, prioridad o asignaciones lleva el id de una persona** (**minimización de datos**). Asignar guarda a la vez el cambio de estado y la asignación: con el nombre en uno y el id en el otro, bastaría emparejarlos por la hora para saber quién es cada id.
3. **Quién hizo el cambio va en `ActorResponse`**, igual en estados y en prioridad:
   - `SELF`, si es quien mira. No lleva nombre ni rol: la pantalla dice "Tú".
   - `REPORTER`, si es quien la reportó. Nunca lleva nombre.
   - `SYSTEM`, si lo hizo el sistema.
   - `STAFF`, el resto. Lleva `name` y `role` para operador y administrador, y solo `name` para el técnico, en los cambios de la tabla.
4. **Cada persona se busca una vez por página.** Una página de 100 cambios suele ser de tres o cuatro personas (**rendimiento**).
5. **Al técnico, asignaciones y prioridad le devuelven una fila, sin paginar.** El `pageToken` no va firmado: con uno fabricado podría recorrer el resto. Se ignoran `pageToken` y `pageSize`, y `nextPageToken` es nulo.
6. **Una sola clase, `ActionRules`, decide el botón y el permiso** (**mantenibilidad**). La usan `available-actions` y todas las acciones de estado, que lo comprueban con la fila bloqueada. La tabla de transiciones sigue en `IncidentStatus.canTransitionTo`. En `:set-priority` decide `incidents`, como hoy, para conservar sus códigos de error; el test de la tabla comprueba que coinciden.
7. **`available-actions` ayuda a pintar, no autoriza.** Si algo cambia entre medias, la acción responde 409, 403 o 404 (**seguridad**).
8. **Fuera de sus departamentos, el técnico recibe 404 también al empezar y resolver.** Hoy el 403 y el 409 le dicen que la incidencia existe y en qué estado está. Además, hoy puede resolver quien la empezó y ya no está en el departamento.
9. **Los historiales no se modifican, y lo impide la base de datos.** Un trigger rechaza `UPDATE`, `DELETE` y `TRUNCATE` en `status_changes` y `priority_changes`. No se pierde trazabilidad: quién y por qué se siguen guardando ahí y en la auditoría. El límite: un administrador de la base puede desactivar el trigger a propósito. Protege de errores y de cambios por SQL normales, no de quien administra la base.
10. **La respuesta de los plazos y de las sugerencias pierde `updatedBy` y `updatedAt`.** Ninguna pantalla los usa, y el dato está en la auditoría.

## Justificación del diseño

<table>
<tr><th rowspan="2">Decisión</th><th colspan="2">Trade-offs</th></tr>
<tr><th>Mejora</th><th>Coste</th></tr>
<tr>
<td>El servidor filtra según el rol<br>(<b>mínimo privilegio</b>)</td>
<td>Lo oculto no llega al navegador<br>(<b>seguridad</b>)</td>
<td>La respuesta depende de quien pregunta: hace falta un test por rol<br>(<b>mantenibilidad</b>)</td>
</tr>
<tr>
<td>El servidor manda los nombres</td>
<td>La web no necesita ids ni más peticiones<br>(<b>seguridad</b>)</td>
<td>Dos consultas por persona distinta de la página<br>(<b>rendimiento</b>)</td>
</tr>
<tr>
<td><code>available-actions</code> y <code>ActionRules</code></td>
<td>Una regla se cambia en un sitio, y el botón y el permiso no se separan<br>(<b>mantenibilidad</b>)</td>
<td>Una petición más al abrir el detalle, salvo al técnico en asignada o en curso. Y cinco acciones leen una vez más la fila, que ya está bloqueada<br>(<b>rendimiento</b>)</td>
</tr>
<tr>
<td>404 fuera del ámbito</td>
<td>No se puede averiguar el estado de incidencias ajenas<br>(<b>seguridad</b>)</td>
<td>El técnico no sabe si no existe o si ya no es suya<br>(<b>coste</b>)</td>
</tr>
<tr>
<td>Trigger en los historiales</td>
<td>Nadie reescribe quién hizo qué, tampoco por SQL, salvo un administrador de la base que desactive el trigger a propósito<br>(<b>fiabilidad</b>)</td>
<td>Corregir un dato exige una migración, y cuatro tests preparan o limpian sus datos de otra forma<br>(<b>mantenibilidad</b>)</td>
</tr>
</table>

**Descartado:**

| Alternativa | Por qué no |
|---|---|
| Ocultar los datos en la web | Siguen llegando al navegador |
| Una respuesta distinta por rol | Cuatro contratos para lo mismo. Basta uno con campos nulos |
| Ampliar la tabla de reglas de la web | La copia volvería a quedarse atrás |
| Meter las acciones en `IncidentResponse` | Es de `incidents`, que no puede depender de `lifecycle` ([ADR-0003](../../../architecture/adrs/0003-monolito-modular-por-dominio.md)) |
| Firmar el `pageToken` | Una clave más que guardar para un caso que se resuelve sin paginar |
| Guardar `available-actions` en caché | Cambia con cada acción y con cada persona |

## Criterios de aceptación

Cada criterio tiene al menos un test.

**Qué ve cada rol**

1. Dada una incidencia con todos los cambios de la tabla, cuando la consulta cada rol, entonces cada historial devuelve exactamente lo de la tabla. Un test por rol compara la respuesta entera, campo a campo.
2. Dado cualquier rol, entonces ninguno de los tres historiales lleva el id de una persona ni de un equipo.
3. Dado un cambio de quien mira, de quien la reportó, del sistema o de otro empleado, entonces el tipo es `SELF`, `REPORTER`, `SYSTEM` o `STAFF`.
4. Dado un empleado que ya no existe, entonces sale como `STAFF`, sin nombre, y la respuesta no falla.
5. Dada una página con 100 cambios de dos personas, entonces cada una se busca una sola vez.
6. Dado un técnico, cuando pide `/assignments` o `/priority-changes`, entonces recibe la asignación activa o el último cambio, y nada más. Con un `pageToken` fabricado recibe lo mismo.
7. Dada una incidencia asignada a un técnico o a un equipo, entonces la asignación trae su nombre, también si el equipo está de baja.
8. Dado un técnico o un administrador, cuando pide `/priority-suggestion`, entonces responde 403.
9. Dado un auditor, cuando pide `/status-changes`, entonces responde 403, y el contrato lo dice.
10. Dado cualquier cambio, entonces quién lo hizo y su motivo se siguen guardando en `status_changes` o `priority_changes`, y en la auditoría como hasta ahora.
11. Dados los plazos y las sugerencias por categoría, entonces la respuesta no lleva `updatedBy` ni `updatedAt`.

**Qué puede hacer cada rol**

12. Dada cada fila de las dos tablas de acciones, entonces `available-actions` devuelve exactamente esas acciones. Un test recorre las tablas enteras: cada acción ofrecida se acepta con 200 y todas las demás se rechazan con 403, 404 o 409, sin cambiar nada.
13. Dada cada fila, entonces `canContribute` coincide con lo que responde de verdad enviar un comentario.
14. Dada una petición sin sesión, entonces 401. Con un id que no es un número, 400. Si no puede verla, 404.
15. Dado un técnico de otro departamento, cuando empieza o resuelve, entonces 404 en cualquier estado, y no cambia nada.
16. Dado un técnico que la empezó y ya no está en el departamento, cuando la resuelve, entonces 404 y no cambia nada.
17. Dado un técnico del departamento que no es el elegido o no la empezó, entonces sigue recibiendo 403.
18. Dada una incidencia que se reasigna mientras un técnico la empieza, entonces no la empieza quien ya no puede.

**Historiales**

19. Dado un `UPDATE`, un `DELETE` o un `TRUNCATE` sobre `status_changes` o `priority_changes`, entonces la base de datos lo rechaza. Añadir filas funciona, también con la carga de `scripts/volume-data`.

**Web**

20. Dado el detalle, entonces los botones y los formularios de comentario y archivo salen de `available-actions`. La web no calcula ninguno.
21. Dado un técnico en una incidencia en la que no puede aportar, entonces no ve esos formularios.
22. Dados los tres historiales, entonces se ve "Tú", "El personal", "El sistema", "Persona que reportó" o el nombre, y la hora exacta de cada cambio.
23. Dada la tarjeta de asignación, entonces el personal ve el departamento, a quién se encargó y quién la empezó. Si la prioridad fue sugerida, pone "Sugerida".
24. Si falla la carga de las acciones, entonces se avisa y se puede reintentar, y el resto del detalle se ve.
25. Dado un envío en marcha, entonces los demás botones del panel están desactivados.
26. Dado un 409 porque otra persona cambió la incidencia, entonces el aviso ofrece "Actualizar incidencia".
27. Dado un técnico, equipo o departamento rechazado al asignar, entonces las listas se vuelven a pedir, la elección se vacía y el motivo escrito se conserva.

**Limpieza**

28. Dada la limpieza, entonces va en su propio commit y los tests que ya había pasan sin cambiar lo que comprueban.
29. Dado cada cambio de estado guardado, entonces se cuenta en la métrica desde un único sitio (cierra la deuda D-L22).

## Contrato (ADR-0008)

**Nuevo:**

| Método | Ruta | Rol | Respuesta | Errores |
|---|---|---|---|---|
| GET | `/api/v1/incidents/{id}/available-actions` | Quien puede ver la incidencia | 200 `AvailableActionsResponse` | 400 `MALFORMED_REQUEST`, 401, 404 `INCIDENT_NOT_FOUND` |

```java
record AvailableActionsResponse(List<LifecycleAction> actions, boolean canContribute) {}

enum ActorType { SELF, REPORTER, STAFF, SYSTEM }
record ActorResponse(ActorType type, String name, Role role) {}   // name y role, nulos si no se pueden ver
```

`LifecycleAction` gana `SET_PRIORITY`, que no lleva a ningún estado.

**Antes y después:**

| Respuesta | Antes | Después |
|---|---|---|
| `StatusChangeResponse` | `id`, `incidentId`, `actorId`, `fromStatus` y `toStatus` (texto), `reason`, `createdAt` | `actor` en vez de `actorId`. Los estados pasan a enumerado: el JSON es igual. `reason` llega nulo si no se puede ver |
| `PriorityChangeResponse` | `id`, `incidentId`, `actorId`, `oldPriority`, `newPriority`, `reason`, `assisted`, `createdAt` | `actor` en vez de `actorId` |
| `AssignmentResponse` | `id`, `incidentId`, `departmentId`, `technicianId`, `assignedBy`, `startedAt`, `endedAt`, `designatedTechnicianId`, `designatedTeamId` | `id`, `incidentId`, `departmentId`, `designatedTechnicianName`, `designatedTeamName`, `acceptedByName`, `startedAt`, `endedAt` |
| `PrioritySuggestionResponse` | `categoryId`, `priority`, `updatedBy`, `updatedAt` | `categoryId`, `priority` |
| `AutoCloseDeadlineResponse` | `categoryId`, `days`, `updatedBy`, `updatedAt` | `categoryId`, `days` |

| Ruta | Antes | Después |
|---|---|---|
| `POST :start` y `:resolve`, técnico fuera de su ámbito | 403 o 409, según el estado | 404 `INCIDENT_NOT_FOUND` |
| `GET /assignments` y `/priority-changes`, técnico | El historial entero, paginado | Una fila |
| `GET /priority-suggestion`, técnico y administrador | 200 | 403 `FORBIDDEN` |
| `GET /status-changes`, auditor | 403, sin declarar | 403, declarado |

**Ejemplo.** El mismo cambio, `VALIDATED → ASSIGNED`, según quién mira:

| Quién mira | `actor` | `reason` |
|---|---|---|
| Ciudadano | `{"type": "STAFF", "name": null, "role": null}` | `null` |
| Técnico | `{"type": "STAFF", "name": "Ana López", "role": null}` | `"Farola sin luz, llevar escalera"` |
| Otro operador | `{"type": "STAFF", "name": "Ana López", "role": "OPERATOR"}` | `"Farola sin luz, llevar escalera"` |
| La propia Ana | `{"type": "SELF", "name": null, "role": null}` | `"Farola sin luz, llevar escalera"` |

El cambio rompe el contrato anterior. Su único cliente es la web, que cambia en la misma PR (la segunda del [plan](plan.md)).

## Eventos (ADR-0004)

No cambia ninguno. Los eventos siguen llevando ids: no salen al navegador.

## Datos (ADR-0005)

Una migración de `lifecycle` añade los triggers a `status_changes` y `priority_changes`. No cambia ninguna columna ni ninguna fila. Las dos entidades pasan a `@Immutable`.

## Qué deja de valer de otras specs

Cada spec lleva una nota con fecha que enlaza a esta. Su texto no se cambia, salvo el mensaje del panel sin acciones en `frontend/002`.

| Spec | Qué decía | Ahora |
|---|---|---|
| [001](../001-cambios-de-estado/spec.md) | Decisión 5: el historial completo lo ven los cuatro roles sin restricción | Cada rol ve lo de la tabla |
| [001](../001-cambios-de-estado/spec.md) | Contrato: el historial no responde 403, y lleva `actorId` y los estados como texto | 403 al auditor, `actor` y enumerado |
| [002](../002-asignacion/spec.md) | Decisión 11 y criterio 15: el técnico recibe todas las asignaciones, paginadas | Recibe solo la activa |
| [002](../002-asignacion/spec.md) | Contrato: `AssignmentResponse` con `technicianId` y `assignedBy` | Nombres, sin ids |
| [002](../002-asignacion/spec.md) | Decisión 6: otro técnico que resuelve recibe 403 | 404 si no es de su departamento |
| [004](../004-prioridad/spec.md) | Decisión 6 y criterio 7: el técnico ve el historial de prioridad | Ve solo el último cambio |
| [004](../004-prioridad/spec.md) | Contrato: `PriorityChangeResponse` con `actorId` | `actor` |
| [010](../010-tecnicos-por-departamento/spec.md) | Criterios 2, 4 y 5: fuera de sus departamentos, `:start` da 403 | 404 |
| [010](../010-tecnicos-por-departamento/spec.md) | Criterio 6: primero el 409 del estado y al final el 403 del departamento | Rol, 404 si no existe o no es suya, 409, y 403 si no es el elegido |
| [010](../010-tecnicos-por-departamento/spec.md) | Criterios 19 a 22 y P-2: la web decide "Empezar" con los departamentos de `/users/me` | Lo dice `available-actions` |
| [012](../012-prioridad-asistida/spec.md) | Decisión 5 y criterio 8: técnico y administrador consultan la sugerencia de una incidencia | Solo el operador |
| [012](../012-prioridad-asistida/spec.md) | Criterio 1: la respuesta lleva `updatedBy` y `updatedAt` | No los lleva |
| [015](../015-asignar-a-tecnico-o-equipo/spec.md) | Criterio 6: el historial devuelve `designatedTechnicianId` | Devuelve el nombre |
| [015](../015-asignar-a-tecnico-o-equipo/spec.md) | Criterios 15 y 17: el elegido que dejó el departamento recibe 403 | 404 |
| [015](../015-asignar-a-tecnico-o-equipo/spec.md) | Criterio 28 y Q-5: la web decide "Empezar" con `teamIds` | Lo dice `available-actions` |
| [017](../017-plazo-de-cierre-por-categoria/spec.md) | Criterio 1: la respuesta lleva `updatedBy` y `updatedAt` | No los lleva |
| [018](../018-reasignar-en-curso/spec.md) | Criterio 6 y contrato: tras reasignarla en curso, el técnico anterior recibe 409 al resolver | 404 si pasa a otro departamento, y 409 si sigue en el suyo |
| [frontend/002](../../frontend/002-acciones-del-personal/spec.md) | Criterio 1 y tabla del panel: la web elige los botones por rol y estado | Los dice `available-actions` |
| [frontend/002](../../frontend/002-acciones-del-personal/spec.md) | Decisión 1: "Resolver" se muestra a todo técnico | Solo a quien la empezó, en la ficha de intervención |
| [frontend/002](../../frontend/002-acciones-del-personal/spec.md) | Decisión 4: `INVALID_DEPARTMENT` sale en un aviso general | Sale en su campo, y la lista se vuelve a pedir |
| [frontend/014](../../frontend/014-departamento-e-historial-de-prioridad/spec.md) | Criterio 3 y contrato: el técnico recibe los dos historiales enteros, y cada cambio lleva el id de quien lo hizo | Recibe solo la asignación activa y el último cambio, y llega `actor` |
| [frontend/015](../../frontend/015-ficha-de-intervencion-tecnica/spec.md) | Alcance, criterio 1 y contrato: la ficha sale si `technicianId` es el usuario actual | Sale si `available-actions` trae `RESOLVE` |
| [frontend/015](../../frontend/015-ficha-de-intervencion-tecnica/spec.md) | Alcance: los demás técnicos conservan los formularios de comentario y archivo, también si falla la consulta | No los ven si no pueden aportar o si no se sabe |

## Impacto en otros módulos

| Módulo | Qué cambia | Quién lo revisa |
|---|---|---|
| `identity` | Un método en `UserDirectory`: `teamNameOf(teamId)`, el nombre del equipo, también de baja | @IgnacioUMA |
| `frontend`, administración | La fecha exacta de `AuditLogPage` pasa a `lib/format.ts`, sin cambiar lo que pinta | @IgnacioUMA |
| `frontend`, detalle de la incidencia | Los historiales, la asignación, la ficha de intervención y la página usan las respuestas nuevas | @juanjosolerg |
| `search` | Un test limpia sus datos sin borrar los historiales | @juanjosolerg |
| `incidents` | Un caso de `VolumeDataIntegrationTest` desactiva el trigger en su copia. Su código no cambia | @fernan92005 |

`GET /users/me` conserva `teamIds`, aunque la web deja de usarlo aquí: es de `identity`.

## Supuestos

- `[CONFIRMADO]` El administrador no tiene ninguna acción ni ve la sugerencia de una incidencia: gestiona las de cada categoría.
- `[CONFIRMADO]` Solo un ciudadano puede reportar, así que quien la reportó nunca es personal.
- `[CONFIRMADO]` Cada acción se reconoce por el estado al que lleva: no hay dos que lleguen al mismo estado con distinta visibilidad.
- `[INFERIDO]` El nombre y el rol son los actuales, no los del momento del cambio.
- `[INFERIDO]` En su última fila de prioridad, el técnico ve también la prioridad anterior: es parte de qué cambió.

## Preguntas abiertas

Ninguna.
