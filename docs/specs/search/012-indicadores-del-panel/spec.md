---
estado: implementada
modulo: search
rf: [RF15, RF17]
autor: Javi
fecha: 2026-12-07
---

# 012 · Indicadores del panel de operación

Issue: #245 · DD-006 (7.2 a 7.5) · ADR-0019

## Objetivo

El personal necesita saber cuántas incidencias hay, en qué estado, de qué categoría, prioridad y distrito, y cuánto se tarda en resolverlas, para un periodo y una zona (RF15 y RF17). Hoy no existe ninguna consulta así, y componerla en cada petición con los módulos dueños no cumple el rendimiento con 100.000 incidencias (DD-006, 6.1).

Esta spec monta la parte de servidor del DD-006: la tabla de resumen `incident_facts` de `search`, el proyector que la mantiene con eventos, el relleno inicial y `GET /api/v1/search/indicators`. La pantalla `/panel` va en una spec de `frontend` aparte.

## Alcance

- Incluye:
  - La tabla `incident_facts` (migración de `search`) con los datos mínimos de cada incidencia (DD-006, 7.3).
  - El proyector, que escucha `IncidentCreated`, `IncidentStatusChanged`, `IncidentPriorityChanged` e `IncidentAssigned` y actualiza cada dato solo si el evento es más nuevo (7.4).
  - El relleno inicial: recorre por páginas las incidencias existentes con `IncidentService.searchForStaff` en orden `OLDEST` (fecha de creación e id, que no cambian), las fechas y el departamento activo con `StatusChangeService.resolutionDates` (#303) y los distritos con `UrbanContextService` en sublotes de como mucho 101 ids (ADR-0015). Se puede relanzar.
  - `GET /api/v1/search/indicators` con totales, grupos acotados, tiempo de resolución y serie semanal opcional.
  - El ámbito del técnico desde las fuentes vigentes (7.5): `UserDirectory.departmentIdsOf` e `incidentIdsAssignedTo`.
- Fuera de alcance:
  - La pantalla `/panel` (spec de `frontend` aparte).
  - `reports` distinto de `incidents` y la unión o separación de reportes: llega con el DD-004. Hasta entonces `report_count` vale 1 y `reports` es igual a `incidents`.
  - Filtrar el mapa por distrito con la tabla (Q-4 del DD-006).
  - Métricas de Micrometer del panel (DD-007).

## Criterios de aceptación

**Endpoint**

1. Dado un `OPERATOR` o un `ADMIN` y un periodo (`createdFrom`, `createdTo`), cuando consulta `GET /api/v1/search/indicators`, entonces recibe 200 con `totals`, `byStatus`, `byCategory`, `byPriority`, `byDistrict` y `resolutionTime` de las incidencias creadas en ese periodo (fechas inclusivas en `Europe/Madrid`), que cuadran con los datos de prueba.
2. Dados los filtros opcionales `statuses`, `categoryId`, `priority`, `districtId` y `departmentId`, entonces todos los agregados se calculan solo con las incidencias que los cumplen.
3. Dado `series=WEEK`, entonces se añade `series` con una entrada por semana (lunes a domingo) del periodo, con las creadas y las resueltas por primera vez esa semana; sin `series`, no se calcula.
4. Dados los grupos, entonces `open` cuenta `REPORTED`, `VALIDATED` y `REOPENED`, e `inResolution`, `ASSIGNED` e `IN_PROGRESS`.
5. Dada una incidencia en 0, 1 o varios distritos (una en un límite puede estar en dos), entonces los totales, los demás grupos, el tiempo de resolución y la serie la cuentan **una sola vez**; en `byDistrict` cuenta una vez en **cada** distrito suyo, y sin ninguno, en el grupo `districtId: null`. Por eso la suma de `byDistrict` puede ser mayor que `totals.incidents`, y el contrato lo dice. Con `districtId`, cuenta si alguno de sus distritos es ese, igual que en la bandeja.
6. Dado el tiempo de resolución, entonces es de la creación al primer `RESOLVED`, en horas, de las incidencias del periodo que ya lo tienen; se dan la mediana, el p90 y el número de incidencias (`sampleSize`). Sin ninguna: `medianHours` y `p90Hours` nulos y `sampleSize` 0.
7. Dado `dataAsOf`, entonces es el instante del último evento aplicado a alguna fila de la tabla, o nulo si está vacía.
8. Dadas fechas ausentes, invertidas o un rango de más de 366 días, un `statuses`, `priority` o `series` que no existe, o un `categoryId` o `departmentId` no positivos, entonces responde 422 `VALIDATION_ERROR` sin consultar la tabla.
9. Sin token, 401; con `CITIZEN`, 403 `FORBIDDEN`.

**Ámbito del técnico (RQ-07)**

10. Dados dos técnicos de departamentos distintos, cuando consultan con los mismos filtros, entonces cada uno solo cuenta las incidencias asignadas ahora a alguno de sus departamentos, en totales, grupos, tiempo de resolución y serie.
11. Dado un técnico sin departamentos, entonces recibe 200 con todo a cero.
12. Dado un técnico con un `departmentId` que no es suyo, entonces 403 `FORBIDDEN`; con uno suyo, solo cuenta ese departamento.
13. Dada una reasignación de A a B ya confirmada en `lifecycle`, cuando el evento aún no ha llegado al proyector, entonces el técnico de A ya no la cuenta y el de B sí: el permiso sale de `incidentIdsAssignedTo`, no de la tabla.
14. Dado que `departmentIdsOf` o `incidentIdsAssignedTo` fallan, entonces responde 500 `INTERNAL_ERROR` y no devuelve ningún agregado.

**Proyector (RQ-03)**

15. Dado `IncidentCreated`, entonces se crea la fila con su categoría, estado `REPORTED` y fecha de creación; si ya existe (evento repetido o relleno previo), no cambia nada.
16. Dados `IncidentStatusChanged`, `IncidentPriorityChanged` e `IncidentAssigned`, entonces cada uno actualiza solo su dato (estado y fechas de resolución y cierre; prioridad; departamento), y solo si su `occurredAt` es posterior al instante guardado de ese dato.
17. Dados los mismos eventos repetidos, desordenados o llegados antes que `IncidentCreated`, entonces la fila final es la misma que con el orden correcto. Un evento de una incidencia sin fila crea una fila parcial que `IncidentCreated` o el relleno completan.
18. Dado `IncidentStatusChanged` con `actorId` nulo (cierre automático), entonces se aplica igual.

**Relleno inicial**

19. Dadas incidencias creadas antes de la tabla (o cargadas por SQL, R-2), cuando se lanza el relleno, entonces cada una tiene su fila con categoría, estado, prioridad, fechas de primera resolución y cierre, departamento activo y distrito, leídos por páginas de como mucho 1.000.
20. Dado un relleno lanzado dos veces, o con eventos aplicándose a la vez, entonces el resultado es el mismo: el relleno solo escribe un dato si es más nuevo que el guardado, como el proyector.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Respuesta | Errores |
|---|---|---|---|---|
| GET | `/api/v1/search/indicators` | `OPERATOR`, `TECHNICIAN`, `ADMIN` | 200 `IndicatorsResponse` | 401, 403 `FORBIDDEN`, 422 `VALIDATION_ERROR`, 500 `INTERNAL_ERROR` |

Parámetros: `createdFrom` y `createdTo` (obligatorios, `YYYY-MM-DD`, como mucho 366 días), `statuses`, `categoryId`, `priority`, `districtId`, `departmentId` y `series` (`WEEK`), como en el DD-006 (7.2).

```java
record IndicatorsResponse(Scope scope, Instant dataAsOf, Totals totals, List<StatusCount> byStatus,
                          List<CategoryCount> byCategory, List<PriorityCount> byPriority,
                          List<DistrictCount> byDistrict, ResolutionTime resolutionTime, List<WeekPoint> series) {}
record Totals(long reports, long incidents, long open, long inResolution, long resolved, long closed, long rejected) {}
record ResolutionTime(Double medianHours, Double p90Hours, long sampleSize) {}
record WeekPoint(LocalDate weekStart, long created, long resolved) {}
```

`byDistrict` cuenta cada incidencia en cada uno de sus distritos, así que su suma puede superar `totals.incidents` (criterio 5); el resto de grupos suma exactamente los totales. Sin paginar: cada grupo tiene como mucho tantos elementos como su catálogo (decenas) y la serie, 53 puntos (Q-3 del DD-001). Se regenera `docs/api/openapi.json`.

## Decisiones de diseño

1. **Agregados en SQL sobre `incident_facts`.** Un `group by` por grupo y `percentile_cont` para la mediana y el p90, todo filtrado por los mismos criterios. Nada se carga en memoria.
2. **Ámbito del técnico por ids vigentes.** Para el técnico, `search` junta los ids de `incidentIdsAssignedTo` de sus departamentos y los pasa a las consultas (`incident_id = any(:ids)`). Con muchos ids es el riesgo R-4 (deuda D-L8); se mide en el experimento 4.
3. **Una marca de tiempo por dato** (`status_at`, `priority_at`, `department_at`, `district_at`) con actualizaciones condicionales en SQL (`where ... < :occurredAt`), para que el proyector sea idempotente sin bloqueos.
4. **El distrito, por ahora, solo con el relleno.** Mientras no exista un evento de distrito de `urbancontext` (DD-006, 7.2), las incidencias nuevas cuentan como "sin distrito" hasta el siguiente relleno. Queda como deuda D-S3. Cuando llegue, tendrá que traer **todos** los distritos de la incidencia (0, 1 o varios), no uno solo, para no perder lo que hoy da el contrato de `urbancontext`.
5. **Distritos como conjunto.** `UrbanContextResponse.districts` es una lista y una incidencia en un límite conserva varias coincidencias. No se elige la primera: se guardan todas y cada agregado dice cómo cuenta (criterio 5).
6. **Recorrido estable del relleno.** `searchForStaff` en orden `OLDEST` pagina por `(created_at, id)`, que no cambian; así un cambio de prioridad durante el relleno no saca ninguna incidencia del recorrido (con el orden por prioridad sí podría). Las páginas son de 100 (el máximo de esa fachada es 101), y con 100 ids cada página cabe en un sublote de `filterIncidentIdsByDistrict`.
7. **El relleno es un método de `search` sin endpoint**, que se lanza al arrancar si la tabla está vacía y desde los scripts de los experimentos (R-2). No usa SQL sobre tablas ajenas.

## Eventos (ADR-0004)

- Consume: `IncidentCreated` (`incidents`), `IncidentStatusChanged`, `IncidentPriorityChanged` e `IncidentAssigned` (`lifecycle`, ADR-0019).
- Publica: ninguno.

## Datos (ADR-0005)

Migración `V<fecha>__search_create_incident_facts.sql` con las columnas del DD-006 (7.3) salvo `district_id`, e índice `(created_at)`. Los distritos van en una tabla aparte, `incident_fact_districts (incident_id, district_id)`, con clave primaria compuesta e índice `(district_id, incident_id)`: una fila por distrito, ninguna si no tiene. `district_at` sigue en `incident_facts`, y al aplicar un distrito más nuevo se sustituye el conjunto entero de esa incidencia. Los demás índices, solo si el experimento 4 los justifica.

## Impacto en otros módulos

- **`incidents` (Fernando):** `IncidentCreated` gana `categoryId` (DD-006, 7.2), compatible con los eventos ya guardados (`categoryId` nulo). Lo añade Fernando en su PR de la auditoría del alta (Q-1). El relleno usa `searchForStaff` con `IncidentSearchOrder.OLDEST` (spec `search/011`), sin cambios en `incidents`.
- **`lifecycle` (José):** usa `IncidentPriorityChanged` (#289), `resolutionDates` (#303) e `IncidentAssigned` (#286), los tres ya integrados. Sin cambios nuevos.
- **`urbancontext` (Juanjo):** el relleno usa `listDistricts` y `filterIncidentIdsByDistrict` en sublotes de como mucho 101 ids, el límite de la fachada (ADR-0015). Sin cambios en `urbancontext`. El evento del distrito queda para cuando haya su spec (Q-2).
- **`identity` (Nacho):** `UserDirectory.departmentIdsOf`, ya integrado.

## Supuestos

- `[CONFIRMADO]` ADR-0019 permite a `search` escuchar los tres eventos de `lifecycle` y usar `resolutionDates` y `incidentIdsAssignedTo`.
- `[CONFIRMADO]` #289 y #303 ya están integradas.
- `[PENDIENTE]` `categoryId` en `IncidentCreated` (Fernando, Q-1) antes del paso 2 del plan.
- `[INFERIDO]` Recorrer los distritos (decenas) por cada página del relleno con `filterIncidentIdsByDistrict` es asumible: el relleno se lanza pocas veces.

## Deuda técnica

- **D-S3 (nueva):** el distrito de las incidencias nuevas solo llega con el relleno, hasta que exista `IncidentContextResolved`.

## Preguntas abiertas

- **Q-1 (Fernando), resuelta:** añade `categoryId` a `IncidentCreated` en su PR de la auditoría del alta.
- **Q-2 (Juanjo), abierta:** el evento de distrito de `urbancontext`, con todos los distritos de la incidencia (decisión 4), en su propia spec. Hasta entonces sigue D-S3 y esta spec no depende de él.
