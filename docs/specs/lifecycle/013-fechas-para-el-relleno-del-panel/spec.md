---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF15, RF17]        # los indicadores del panel, que calcula search con estas fechas
autor: Jose Javier
fecha: 2026-12-05
---

# 013 · Fechas para el relleno del panel

Issue: #258 · Lo consume el relleno inicial del panel de operación del DD-006 (Javi, 7.3 y R-2)

## Objetivo

El panel de operación (DD-006) calcula el tiempo de resolución con una tabla de resumen propia de `search`, `incident_facts`, que se mantiene con eventos. Al crearla, y después de cada carga por SQL de los experimentos (R-2), hay que rellenarla con las incidencias que ya existen, y `search` no puede leer `status_changes` (ADR-0003). Esta spec añade a `lifecycle` un método público y paginado por cursor que da, por incidencia, la fecha del primer `RESOLVED`, la del cierre y el departamento de su asignación activa. Con el departamento en la misma página, el relleno no necesita pedir la lista entera, sin paginar, de `incidentIdsAssignedTo` de cada departamento (deuda D-L8).

## Alcance

- Incluye:
  - `StatusChangeService.resolutionDates(int pageSize, String pageToken)`, en el paquete raíz de `lifecycle`, sin endpoint ni rol, y su DTO `IncidentResolutionDates`.
  - La consulta sobre `status_changes`, con el departamento de la asignación activa sacado de `assignments` en la misma consulta de la página, sin tablas nuevas.
  - La medición de la consulta con la carga por SQL de 100.000 y 1.000.000 de incidencias (decisión 7).
- Fuera de alcance:
  - El relleno inicial y la tabla `incident_facts`, que son de `search` (DD-006 7.3, spec `search/0xx`).
  - El ADR que deja a `search` usar este método: es el ADR-0019, aceptado en la #297.
  - Los eventos del panel (`IncidentPriorityChanged`, #257; `IncidentAssigned`, #225).
  - Paginar `AssignmentService.incidentIdsAssignedTo` (deuda D-L8, que esta spec no cambia): el relleno ya no lo necesita, porque cada fila trae su departamento (decisión 8).
  - Índices nuevos, salvo que la medición los justifique (decisión 7).

## Decisiones de diseño

1. **Un método público sin endpoint ni rol**, como `AssignmentService.incidentIdsAssignedTo` (spec `002`, decisión 12). Solo lo llama `search` desde su tarea de relleno, que no tiene usuario: el método no lee `CurrentUserService` ni exige rol. No hay ruta HTTP, así que no cambia el contrato OpenAPI.
2. **En `StatusChangeService`**, el dueño de `status_changes`. Lectura con `@Transactional(readOnly = true)`, una transacción por página.
3. **Una fila por incidencia con al menos un cambio de estado**, en orden ascendente de `incidentId`. Una incidencia sin ningún cambio (en `REPORTED` desde que se creó) no tiene fechas y no aparece: `search` crea su fila al recorrer las incidencias de `incidents` y deja las fechas nulas (DD-006 7.3). Confirmado por Javi (decisión 9).
4. **Las fechas:**
   - `firstResolvedAt`: el `createdAt` más antiguo de los cambios con `toStatus = RESOLVED`. Una incidencia reabierta y vuelta a resolver da la fecha del primero.
   - `closedAt`: el `createdAt` del cambio con `toStatus = CLOSED`, a mano o por plazo (spec `006`). `CLOSED` es final, así que hay como mucho uno; si hubiera más, se toma el más antiguo.
   - Nulas si la incidencia no tiene ese cambio. `REJECTED` no es un cierre: una incidencia rechazada da `closedAt` nulo. Confirmado por Javi (decisión 9).
5. **Cursor por `incidentId`.** La página siguiente empieza en el primer `incidentId` mayor que el último devuelto. Así, una incidencia aparece una sola vez aunque cambie de estado mientras se recorren las páginas: si ya salió, no vuelve a salir; si no, sale con sus fechas del momento en que se lee su página. Lo que cambie después lo corrigen los eventos de `IncidentStatusChanged` en `search` (DD-006 7.4).
6. **Página con máximo.** `pageSize` es obligatorio, de 1 a 1.000, y se cuenta en incidencias, no en cambios de estado: nunca devuelve más de `pageSize` filas. Se lee una fila de más para saber si hay página siguiente, como en `CursorPages`. El máximo es mayor que el de los listados de la API (100, `web.PageSizes`), porque el relleno recorre todas las incidencias: con 1.000.000 y páginas de 100 serían 10.000 llamadas. El máximo de 1.000 lo confirma Javi (decisión 9); si la medición muestra que una página de 1.000 es lenta, el plan lo baja.
   - Fuera de rango: `IllegalArgumentException`, porque es un error de programación de quien llama y no hay petición HTTP.
   - El token es opaco, como en el resto de listados (`shared.CursorPage`). Cómo se codifica lo fija el plan: `shared.PageCursor` y `CursorPages` paginan por `(createdAt, id)` y aquí el cursor es solo el `incidentId`. Un token que no se puede decodificar lanza `PageCursor.InvalidPageTokenException`, igual que los demás.
7. **Medir antes de indexar.** `status_changes` ya tiene el índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)`, que empieza por `incident_id`: se espera que la consulta recorra solo los cambios de las incidencias de la página, sin ordenar ni agrupar la tabla entera. Para el departamento, `assignments` ya tiene dos índices que empiezan por `incident_id`: el único parcial `assignments_incident_active_idx (incident_id) where ended_at is null` y `assignments_incident_started_idx (incident_id, started_at desc, id desc)`. Se espera que la parte de las asignaciones busque solo la asignación activa de cada incidencia de la página, sin recorrer la tabla: `assignments` se lee por un índice que empieza por `incident_id`, con una búsqueda por incidencia de la página y sin `Seq Scan`. Se comprueba con la carga por SQL (`scripts/volume-data/`, spec `incidents/010`), que genera reaperturas y cierres por plazo:
   - Con 100.000 y con 1.000.000 de incidencias, `EXPLAIN (ANALYZE, BUFFERS)` de la consulta entera de una página de 1.000, incluida la parte de las asignaciones: la primera y una del final (cursor cerca del `incidentId` mayor).
   - Se anota también cuánto tarda recorrer todas las páginas, como dato para el relleno de `search` (R-2), sin umbral.
   - El resultado va en `medicion.md`, junto a esta spec, con la base, la semilla, la máquina y el plan de ejecución.
   - Si el plan lee o agrupa toda `status_changes`, recorre toda `assignments`, o la página del final lee muchos más bloques que la primera, el índice se propone en el plan con su medición antes y después. Si no, no se añade ninguno: cada índice encarece cada cambio de estado y cada asignación.
   - Nota (2026-12-06): la primera versión de esta decisión pedía leer `assignments` por `assignments_incident_active_idx`. La medición de cuatro formas de la consulta (plan, decisión 5) mostró que la que agrupa primero y busca el departamento con una subconsulta escalar, una búsqueda por incidencia, es la única que no se degrada al final del recorrido con los dos tamaños, y que PostgreSQL la resuelve con `assignments_incident_started_idx` y el filtro `ended_at is null`. Lo que pide la decisión es buscar solo la asignación activa de cada incidencia de la página sin recorrer la tabla, y eso se cumple con cualquiera de los dos índices: la condición se corrige para nombrar lo que se mide (índice que empieza por `incident_id`, una búsqueda por incidencia, sin `Seq Scan`), no se relaja. No se añade ningún índice.
8. **El departamento de la asignación activa** (propuesta de Javi en su revisión de la #303, 2026-12-05). Cada fila lleva `departmentId`: el de la asignación de la incidencia sin `ended_at`, nulo si no tiene ninguna activa. Sale de `assignments` en la misma consulta de la página (una asignación activa como mucho por incidencia, por el índice único parcial), sin tablas nuevas ni otra llamada.
   - Una incidencia reasignada lleva el departamento nuevo: la asignación anterior ya tiene `ended_at`.
   - Las cerradas conservan su asignación activa (spec `002`: una asignación solo termina cuando la sustituye otra), así que llevan ese departamento, igual que `incidentIdsAssignedTo` las incluye.
   - Toda incidencia con asignación tiene al menos un cambio de estado (asignar guarda un `StatusChange` a `ASSIGNED`, también al reasignar), así que la decisión 3 no deja fuera ningún departamento.
   - Con esto, el relleno de `search` saca el departamento en la misma página, en vez de pedir la lista sin paginar de `incidentIdsAssignedTo` por cada departamento (D-L8). Lo recoge también el ADR-0019 (aceptado en la #297).
9. **Respuestas de Javi a las preguntas de la spec** (su revisión de la #303, 2026-12-05, en la que aprueba la spec):
   1. ¿Le sirve que no aparezcan las incidencias sin ningún cambio de estado? **Sí:** su relleno las deja con las fechas nulas al recorrer `incidents` (decisión 3).
   2. ¿`closedAt` solo con `CLOSED`, o también la fecha del rechazo? **Solo `CLOSED`:** el rechazo ya lo cuenta por el estado (decisión 4).
   3. ¿Le vale el máximo de 1.000 por página? **Sí, 1.000** (decisión 6).

   Además propuso el `departmentId` de la asignación activa, que se incorpora en la decisión 8.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dadas cinco incidencias con cambios de estado (una en `RESOLVED`, una en `CLOSED`, una en `VALIDATED`, una en `REJECTED` y una reabierta que sigue en `ASSIGNED`), cuando se recorren todas las páginas con `pageSize` 2, entonces cada una aparece una sola vez, en orden ascendente de `incidentId`, con:
   - la resuelta: `firstResolvedAt`, `closedAt` nulo y el `departmentId` de su asignación;
   - la cerrada: las dos fechas y el `departmentId` de su asignación;
   - la validada y la rechazada: las dos fechas nulas y `departmentId` nulo, porque no tienen asignación;
   - la reabierta: `firstResolvedAt`, `closedAt` nulo y el `departmentId` de su asignación activa.
2. Dada una incidencia sin ningún cambio de estado, cuando se recorren todas las páginas, entonces no aparece.
3. Dadas cinco incidencias, cuando se piden páginas de 2, entonces llegan 2, 2 y 1 filas, y solo la última no tiene `nextPageToken`. Dadas exactamente 2, cuando se pide una página de 2, entonces llegan las 2 sin `nextPageToken`. Dada una incidencia con muchos cambios de estado, cuando se pide una página de 1, entonces llega una sola fila: el tamaño cuenta incidencias, no cambios.
4. Dada una incidencia resuelta, reabierta, vuelta a resolver y cerrada, cuando se consulta, entonces `firstResolvedAt` es la fecha del primer `RESOLVED` y `closedAt` la del cierre.
5. Dada una incidencia cerrada por plazo (`actorId` nulo, spec `006`), cuando se consulta, entonces `closedAt` es la fecha de ese cierre.
6. Dado un recorrido a medias, cuando se resuelve una incidencia de una página ya leída y otra de una página todavía sin leer, entonces la primera no vuelve a aparecer y la segunda aparece una sola vez, con su `firstResolvedAt`.
7. Dado un `pageSize` de 0 o de 1.001, cuando se llama al método, entonces lanza `IllegalArgumentException`. Dado un token que no se puede decodificar, entonces lanza `PageCursor.InvalidPageTokenException`.
8. Dado que no hay usuario actual (tarea sin petición), cuando se llama al método, entonces responde sin consultar `CurrentUserService`.
9. Dado el código, cuando se ejecutan `ModularityTests` y `OpenApiContractTest`, entonces pasan: no hay ciclos ni uso de clases internas, y `docs/api/openapi.json` no cambia.
10. Dadas las cargas por SQL de 100.000 y 1.000.000 de incidencias, cuando se ejecuta `EXPLAIN (ANALYZE, BUFFERS)` de la consulta entera, incluida la parte de las asignaciones, de la primera página y de una del final con `pageSize` 1.000, entonces `medicion.md` recoge los planes y sus tiempos, y la consulta no lee ni agrupa toda `status_changes`, lee `assignments` por un índice que empieza por `incident_id`, con una búsqueda por incidencia de la página y sin `Seq Scan`, y la página del final no lee muchos más bloques que la primera. Si no se cumple, el plan propone el índice con la medición antes y después (decisión 7).
11. Dada una incidencia asignada a un departamento A, otra asignada a A y reasignada a B, y otra asignada a A y después cerrada, cuando se recorren todas las páginas, entonces la primera lleva `departmentId` A, la reasignada lleva el nuevo, B, y la cerrada lleva A (decisión 8).

Los criterios 1 a 6 y el 11 se prueban con un test de integración con Testcontainers (`postgres:16`), con cambios de estado y asignaciones reales de `StatusChangeService` y `AssignmentService`, o guardados con `StatusChangeRepository` y `AssignmentRepository` dentro del módulo. Los criterios 7 y 8, con un test unitario de `StatusChangeService` con los repositorios simulados. El 10 no es un test del CI: es la medición de la decisión 7.

## Contrato

Sin endpoint (decisión 1): no cambia el contrato OpenAPI. API pública de `lifecycle` para otros módulos:

```java
// StatusChangeService, paquete raíz de lifecycle
@Transactional(readOnly = true)
public CursorPage<IncidentResolutionDates> resolutionDates(int pageSize, String pageToken);

// Paquete raíz de lifecycle
record IncidentResolutionDates(Long incidentId, Instant firstResolvedAt, Instant closedAt, Long departmentId) {}
```

- `pageToken` nulo: primera página. `nextPageToken` nulo: última página.
- `departmentId`: el de la asignación activa (sin `ended_at`), o nulo si no tiene (decisión 8).
- Fechas en UTC, con la precisión de `status_changes.created_at` (microsegundos).

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Ninguno: sin tablas, columnas ni índices nuevos (decisión 7). Solo una consulta nueva en `StatusChangeRepository`, sobre `status_changes` y la asignación activa de `assignments`, dos tablas de `lifecycle`.

## Impacto en otros módulos

- **`search` (Javi):** es el único que lo usa, para el relleno inicial de `incident_facts` (DD-006 7.3), también tras la carga por SQL de los experimentos (R-2). Toma de cada fila las fechas y el departamento (decisión 8), sin pedir `incidentIdsAssignedTo` para el relleno. Se lo permite el ADR-0019 (aceptado en la #297), que sustituye al ADR-0014.
- **`lifecycle`:** el README del módulo añade el método a "Lo usa `search`" al implementarlo. "Dependencias permitidas" de `AGENTS.md` y `workspace.dsl` ya los actualizó la #297 con el ADR-0019, no esta spec.
- Deuda: D-L8 no cambia, porque es otro método (`incidentIdsAssignedTo`). Esta spec no añade deuda nueva.

## Supuestos

1. `[CONFIRMADO]` `status_changes` guarda `incident_id`, `to_status` y `created_at`, y solo se añaden filas (`V202610281700__lifecycle_create_status_changes.sql`, spec `001`).
2. `[CONFIRMADO]` Existe el índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)`.
3. `[CONFIRMADO]` `CLOSED` y `REJECTED` son finales, y a `CLOSED` solo se llega desde `RESOLVED` (README del módulo, ciclo de vida).
4. `[CONFIRMADO]` El cierre por plazo deja un `StatusChange` a `CLOSED` con `actorId` nulo (spec `006`).
5. `[CONFIRMADO]` La carga por SQL genera el historial de estados con reaperturas y cierres por plazo, de 1.000 a 1.000.000 de incidencias (`scripts/volume-data/README.md`).
6. `[CONFIRMADO]` El DD-006 (7.3) prevé que el relleno de `search` recorra las incidencias por las fachadas públicas y tome las fechas de este método, sin SQL sobre tablas ajenas.
7. `[CONFIRMADO]` Las incidencias sin cambios de estado no aparecen (decisión 3) y `REJECTED` no cuenta como cierre (decisión 4): revisión de Javi en la #303 (decisión 9).
8. `[CONFIRMADO]` Máximo de 1.000 por página (decisión 6): revisión de Javi en la #303 (decisión 9).
9. `[CONFIRMADO]` `assignments` tiene como mucho una asignación activa por incidencia (índice único parcial `assignments_incident_active_idx (incident_id) where ended_at is null`), y una asignación solo termina cuando la sustituye otra (`V202610301000__lifecycle_create_assignments.sql`, spec `002`).
10. `[CONFIRMADO]` Asignar y reasignar guardan un `StatusChange` a `ASSIGNED` (`AssignmentService`), así que toda incidencia con asignación aparece en el recorrido.

## Preguntas abiertas

Ninguna. Las tres preguntas a Javi están respondidas en la decisión 9.
