---
status: accepted
date: 2026-12-06
---

# Ampliar lo que `search` puede usar de `lifecycle` para el panel de operación

Sustituye a [0014](0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md).

## Contexto

- ADR-0014 deja a `search` (P4) usar de `lifecycle` (P3) **solo** `AssignmentService.incidentIdsAssignedTo`, para el filtro por departamento de RF07. Su criterio de revisión pide un ADR nuevo si `search` necesita más datos de `lifecycle`.
- El DD-006 (panel de operación, validado el 1 de diciembre) calcula los indicadores de RF15 y RF17 en una tabla de resumen propia de `search`, `incident_facts`, alimentada por eventos de dominio (ADR-0004). De `lifecycle` necesita el estado actual, la prioridad actual, el departamento asignado y las fechas de primera resolución y de cierre (7.2 y 7.3).
- Para eso, `search` tiene que escuchar `IncidentStatusChanged` (ya existe), `IncidentPriorityChanged` (#257, spec en borrador `lifecycle/011`) e `IncidentAssigned` (#225, spec en borrador `lifecycle/010`), y rellenar la tabla con las incidencias que ya existen con un método paginado de `lifecycle` (#258).
- RC-02 del DD-006: `search` no lee tablas de otros módulos, y esta ampliación se declara en su ADR porque `ModularityTests` no la detecta (`search` no tiene `allowedDependencies`).
- Atributos de calidad del DD-006 (propuestas hasta medirlas con el DD-007): indicadores con 100.000 incidencias en p95 ≤ 500 ms (RQ-02); un cambio de estado visible en los indicadores en menos de 60 s (RQ-03); el técnico solo ve los indicadores de las incidencias asignadas ahora a sus departamentos (RQ-07); toda lectura masiva paginada o acotada (RQ-05).
- La entrega de eventos es al menos una vez y puede llegar desordenada (ADR-0004).
- `incidentIdsAssignedTo` devuelve todos los ids sin paginar (deuda D-L8). Si se cambia o no, depende de la medición con k6 de la #229.

## Opciones consideradas

1. **Ampliar la dependencia por la API pública de `lifecycle`:** lo que ya permitía ADR-0014, más escuchar sus eventos de estado, prioridad y asignación, y un método paginado por cursor para el relleno inicial.
2. **`search` lee las tablas de `lifecycle`** (una vista materializada sobre `status_changes`, como la alternativa B del DD-006 6.1, o SQL directo para el relleno, como descarta la #258). Rompe ADR-0003: ata `search` al esquema de otro módulo y se rompe si este cambia su esquema.
3. **El panel lee la auditoría** para conocer la prioridad (descartada en la #257 y en la spec `lifecycle/011`). Mezcla el registro de quién hizo qué, con un detalle en texto, con el estado actual, y la auditoría saldrá del monolito (DD-003).
4. **Componer las APIs de los módulos en cada petición** (alternativa A del DD-006 6.1). Sin datos duplicados, pero el distrito y el tiempo de resolución obligan a juntar datos de dos módulos por incidencia y, con 100.000 incidencias, a pasar listas de ids enormes entre módulos: no cumple RQ-02 ni RC-02.

## Decisión

Opción 1. `search` puede usar de `lifecycle` **solo** lo siguiente, siempre del paquete raíz de `lifecycle`:

1. **`AssignmentService.incidentIdsAssignedTo(Long departmentId)`**, con el mismo contrato que fijó ADR-0014: ids de las incidencias cuya asignación activa es de ese departamento, en orden ascendente, sin paginar (deuda D-L8), lista vacía con `departmentId` nulo, sin endpoint ni rol. Lo usan el filtro por departamento de RF07 y el ámbito del técnico en el panel (DD-006 7.5).
2. **Escuchar los eventos públicos** `IncidentStatusChanged`, `IncidentPriorityChanged` (#257) e `IncidentAssigned` (#225), para mantener la tabla de resumen del panel (DD-006 7.2 y 7.3).
3. **Un método paginado por cursor** que `lifecycle` añade en la #258 y que devuelve, por incidencia, la fecha del primer `RESOLVED` y la del cierre (nulas si no las tiene) y el departamento de la asignación activa (nulo si no tiene), para que el relleno no use `incidentIdsAssignedTo` por departamento. **Solo para el relleno inicial** de la tabla de resumen (DD-006 7.3), también tras la carga por SQL de los experimentos (R-2). Nunca devuelve más filas que el tamaño de página.

Reglas:

- Nunca tablas, repositorios, entidades ni subpaquetes de `lifecycle`, ni SQL sobre sus tablas.
- **Consumidores idempotentes que ordenan por `occurredAt`.** Cada evento actualiza solo su dato y solo si su `occurredAt` es posterior al instante guardado de ese dato (`status_at`, `priority_at`, `department_at`); un evento repetido no cambia nada (DD-006 7.4). `IncidentStatusChanged` puede traer `actorId` nulo (cierre automático, spec `lifecycle/006`).
- **El permiso del técnico no sale de la tabla de resumen** (DD-006 7.5). En cada petición, `search` toma sus departamentos con la fachada `identity.UserDirectory.departmentIdsOf` y las incidencias asignadas ahora a cada uno con `incidentIdsAssignedTo`; la tabla aporta los datos de cada incidencia, nunca el permiso. Si la consulta de los departamentos falla, `departmentIdsOf` lanza la excepción, así que el panel responde un error y nunca trata un fallo como "sin departamentos" ni como "todos" (spec `identity/011`, criterio 6). Su `department_id` solo sirve al filtro `departmentId` del `OPERATOR` y del `ADMIN`.
- **Sin ciclos:** `lifecycle` no depende de `search`. Publica sus eventos y expone el método sin saber quién los usa.
- **No incluye un filtro por lotes de ids** (filtrar por departamento solo los ids de una página). Depende de la medición con k6 de la #229; si hace falta, llegará con otro ADR.
- Lo que `search` usa del contexto urbano (ADR-0015 y el evento del distrito del DD-006) queda fuera de este ADR.
- Al aceptarse: ADR-0014 pasa a `superseded by 0019` y se actualizan "Dependencias permitidas" y "Decisiones vigentes" de `AGENTS.md`, el índice de ADR y la relación `search` → `lifecycle` de `workspace.dsl`, que hoy cita ADR-0014.

## Consecuencias

- (+) El panel tiene estado, prioridad, departamento y fechas de resolución y cierre sin leer tablas de `lifecycle`, que sigue siendo el único dueño de esos datos. La frontera se mantiene cuando parte del sistema salga del monolito (DD-001).
- (+) `incidentIdsAssignedTo` no cambia: el filtro de la bandeja sigue funcionando igual.
- (+) Todo lo que `search` puede usar de `lifecycle` queda en un único ADR.
- (−) Más acoplamiento de P4 a P3: un cambio en los tres eventos o en el contrato de los dos métodos obliga a revisar `search`.
- (−) Datos duplicados a propósito y con unos segundos de retraso (RQ-03); la pantalla muestra `dataAsOf`.
- (−) ADR-0014 descartó proyectar las asignaciones por eventos para un solo filtro. Ahora la tabla de resumen las proyecta para los indicadores, pero el permiso y el filtro de la bandeja siguen leyendo la asignación vigente con `incidentIdsAssignedTo`.
- (−) Sigue abierta D-L8: con muchas incidencias por departamento, la lista en memoria y la consulta `in (...)` pueden ser lentas (riesgo R-4 del DD-006).
- Criterio para revisar la decisión: si la medición de la #229 muestra que el filtro por departamento no cumple el SLO de lectura del DD-007, se propone el filtro por lotes con otro ADR. Si `search` necesita algo más de `lifecycle`, también.

## Verificación

- `ModularityTests` falla en el CI si hay un ciclo entre `search` y `lifecycle` o si `search` usa un subpaquete de `lifecycle`.
- Que `search` use solo lo de esta lista no lo comprueba ningún test: se revisa en cada PR de P4, con este ADR como referencia (RC-02).
- La publicación de los eventos, con los tests de las specs `lifecycle/010` y `lifecycle/011`. El método del relleno, con los criterios de la #258: cada incidencia una sola vez con sus fechas y el departamento de su asignación activa, nunca más filas que el tamaño de página y la fecha del primer `RESOLVED` tras una reapertura.
- El proyector, con los tests de RQ-03 del DD-006: evento repetido, desordenado y retrasado, y relleno inicial; la fila final es la misma en todos los casos.
- El ámbito del técnico, con el test de integración de RQ-07 del DD-006 (dos técnicos de departamentos distintos y una reasignación de A a B con el evento retrasado y repetido).
- En el C4, la relación `search` → `lifecycle` cita este ADR tras aceptarlo.
