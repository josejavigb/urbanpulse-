# DD-006 — Panel de operación: mapa, indicadores y filtros

| Metadato | Valor |
|---|---|
| Estado | En revisión (validado por el profesor el 1 de diciembre; faltan los ADR derivados) |
| Autoría | Javi |
| Fecha / última revisión | 2026-11-26 / 2026-12-01 |
| Iteración | Segunda iteración: F1 (panel de operación), con los pendientes V1-01, V1-02, V1-03 y V1-07 |
| Revisores | Juanjo (endpoint del mapa) y Fernando (datos de la incidencia y DD-004) |
| Enlaces | Issue #216 · [Reparto de los DD](README.md) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · [DD-004](DD-004-incidencias-normalizadas.md) · [DD-007](DD-007-observabilidad-sli-slo.md) · [Endpoint del mapa, PR #181](https://github.com/josejavigb/urbanpulse-/pull/181) · Maqueta e integración #204 y #201 · ADR [0003](../architecture/adrs/0003-monolito-modular-por-dominio.md), [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md), [0008](../architecture/adrs/0008-convenciones-api-rest-y-contrato-openapi.md), [0012](../architecture/adrs/0012-frontend-web-react-typescript-con-leaflet.md), [0014](../architecture/adrs/0014-permitir-que-search-consulte-las-asignaciones-de-lifecycle.md), [0015](../architecture/adrs/0015-permitir-que-search-consulte-el-contexto-urbano.md) |

> Cómo leerlo: **[Hecho]** es algo comprobado en el código o en el enunciado; **[Propuesta]** es lo que proponemos y se puede discutir; las preguntas abiertas están en la sección 11. Los umbrales son propuestas hasta que se midan (DD-007).

## 1. Resumen ejecutivo

El personal no tiene una vista de conjunto: la bandeja lista incidencias una a una, `/map` está "En construcción" y no hay estadísticas (RF15) ni análisis por zona (RF17).

Proponemos un **panel de operación** en el frontend con tres piezas que comparten los mismos filtros: los **indicadores**, el **mapa** y la **bandeja**. El mapa usa el endpoint acotado de la PR #181, sin librerías nuevas. Los indicadores salen de una **tabla de resumen propia de `search`**, alimentada por los eventos que ya publican los módulos (ADR-0004), en vez de cruzar tablas de otros módulos.

La razón principal: los indicadores necesitan datos de tres módulos (estado y categoría de `incidents`, tiempos de `lifecycle` y distrito del contexto), y la tabla de resumen es la única opción que lo resuelve **sin romper las fronteras de ADR-0003** y con consultas baratas. El principal riesgo es que los indicadores van unos segundos por detrás de los datos y que hay que ampliar cuatro eventos de otros módulos.

## 2. Contexto y problema

**Situación actual verificable** **[Hecho]**

- **Bandeja** (`/inbox`, spec `search/007`): `GET /api/v1/search/incidents` filtra por estados, categoría, fechas, prioridad, distrito y departamento, paginada por cursor. El filtro por distrito consulta a `urbancontext` en lotes acotados (ADR-0015) y por departamento a `lifecycle` (ADR-0014). Los filtros viven en el estado de la pantalla: al volver del detalle se pierden (V1-07).
- **Duplicados en la bandeja** (spec `frontend/009`, PR #179): el `OPERATOR` confirma o rechaza candidatos desde cada incidencia.
- **Mapa:** `/map` es un hueco "En construcción" (`frontend/src/app/routes.tsx`, `available: false` en `access.ts`). El backend está en la PR #181 (spec `search/008`, ADR-0016 en `proposed`): `GET /api/v1/search/map-incidents` con el rectángulo visible (máximo 0,5° por eje), filtros de estado, categoría, prioridad y fechas, y `{items, truncated}` con `limit` de 500 por defecto y 1000 como máximo. No admite distrito ni departamento.
- **Cartografía:** Leaflet 1.9 y `react-leaflet` 5 (ADR-0012), ya usados en el alta, el detalle y el contexto urbano. No hay librería de agrupación de marcadores ni de gráficas en `frontend/package.json`.
- **Estadísticas y análisis por zona:** no existen (RF15 y RF17, pendientes V1-02 y V1-03).
- **Datos de los que saldrían los indicadores, repartidos por módulos:**
  - `incidents`: estado, categoría, prioridad, fechas de creación y actualización. Un solo índice, por autor y fecha (`incidents_reporter_created_idx`).
  - `lifecycle`: cuándo se resolvió y se cerró cada incidencia (`status_changes`).
  - `urbancontext`: el distrito de cada incidencia (`urban_contexts`). Con el DD-001, el contexto lo calcula el servicio de datos externos y el monolito guarda una foto.
- **Eventos que ya existen:**
  - `IncidentCreated(incidentId, latitude, longitude, createdAt)`, sin categoría ni prioridad;
  - `IncidentStatusChanged(incidentId, fromStatus, toStatus, actorId, occurredAt)`, en todas las transiciones reales;
  - el cambio de prioridad solo publica `AuditableAction`, no un evento de dominio;
  - el cálculo del contexto no publica ningún evento.

**Problema**

- El operador no ve **dónde** están las incidencias ni **cuántas** hay de cada tipo, estado o zona, ni cuánto se tarda en resolverlas.
- Calcular esos indicadores con lo que hay obliga a juntar datos de tres módulos. Hacerlo con SQL sobre sus tablas rompe ADR-0003; hacerlo llamando a sus fachadas incidencia por incidencia no escala (el experimento 4 llega a 1.000.000 de incidencias).

**Motivación**

- F1 es una funcionalidad nueva del profesor, y el mapa es lo primero que hay que terminar en la etapa 2 (`docs/reparto.md`).
- El experimento 3 (pico de altas mientras muchos consultan el mapa) es mío y mide justo esta pantalla.
- El DD-004 cambia qué se cuenta (reportes frente a incidencias operativas), así que conviene decidir ahora dónde se calculan los indicadores.

## 3. Objetivos, no objetivos y alcance

**Objetivos**

- O1. El personal ve en una pantalla los **indicadores**, el **mapa** y la **bandeja**, con los **mismos filtros**, y pasa de uno a otro sin perderlos (V1-07).
- O2. El **mapa** muestra las incidencias de la zona visible con su estado y prioridad, una ficha corta al pulsar y el paso al detalle (RF08).
- O3. Los **indicadores** dan recuentos por estado, categoría, prioridad y distrito, y el tiempo de resolución, para una zona y un periodo (RF15 y RF17).
- O4. Ninguna consulta del panel recorre todas las incidencias en memoria ni llama a otro módulo por cada incidencia.
- O5. El panel sigue siendo útil si falla una parte: sin mapa queda la lista; sin indicadores quedan el mapa y la lista.

**No objetivos**

- N1. **El mapa 3D.** Tiene su propia tarea (#203) y necesitaría otra librería y su ADR (ADR-0012).
- N2. **Informes exportables** (RF19), predicciones o recomendaciones (RF20, RF25).
- N3. **Tiempo real** con WebSocket o similar: el panel se actualiza al cambiar los filtros o con "Actualizar".
- N4. **Capas urbanas** nuevas en el mapa (barrios, paradas). Se valoran después con el DD-002.
- N5. Un servicio aparte para el panel: vive en el monolito, en `search`.

**Dentro del alcance:** la pantalla del panel y el mapa, los filtros compartidos, el contrato de los indicadores, la tabla de resumen de `search`, los eventos que necesita y cómo se adapta al DD-004.

**Fuera del alcance:** el contrato del mapa (ya en la PR #181), la bandeja de RF07 (sin cambios de contrato) y el modelo de reportes e incidencias normalizadas (DD-004).

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF08 | Funcional | El operador mira una zona de Málaga en el mapa | Ve las incidencias de la zona visible con estado y prioridad; al pulsar una, su ficha y el enlace al detalle. Test de la pantalla con MSW | Alta |
| RF15 | Funcional | El operador consulta cuántas incidencias hay y cuánto se tarda | Recuentos por estado, categoría, prioridad y distrito, y mediana del tiempo de resolución, que cuadran con los datos de prueba. Test de integración del endpoint | Alta |
| RF17 | Funcional | El operador analiza un distrito en un periodo | Los mismos indicadores con distrito y fechas, y la evolución por semanas. Test de integración | Media |
| RF07 | Funcional | Los filtros son los mismos en panel, mapa y bandeja | Cambiar un filtro en una vista se refleja en las otras y se conserva al volver del detalle. Test de la pantalla | Alta |
| RQ-01 | Calidad (rendimiento) | Consultar el mapa con la base de datos precargada | p95 ≤ 800 ms con 1.000 puntos (propuesta del DD-007). Experimentos 3 y 4 con k6 | Alta |
| RQ-02 | Calidad (rendimiento) | Consultar los indicadores con 100.000 incidencias | p95 ≤ 500 ms, como las lecturas del DD-007. Experimento 4, antes y después de los índices | Alta |
| RQ-03 | Calidad (frescura) | Un cambio de estado tiene que verse en los indicadores | En condiciones normales, en menos de 60 s (propuesta). Test de integración y medición en el experimento 3 | Media |
| RQ-04 | Calidad (disponibilidad) | Falla el mapa (teselas o endpoint) o los indicadores | El resto del panel sigue funcionando y muestra un error con "Reintentar". Test de la pantalla | Alta |
| RQ-05 | Calidad (escalabilidad) | Toda lectura masiva paginada o acotada (enunciado, DD-001) | El mapa está acotado (ADR-0016), la bandeja va por cursor y los indicadores devuelven grupos de tamaño fijo. Revisión del contrato | Alta |
| RQ-06 | Calidad (usabilidad) | Usar el panel en un móvil de 360 px | Lista y mapa se alternan con pestañas; todo lo que se toca mide al menos 48 px. Test de la pantalla | Media |
| RQ-07 | Calidad (seguridad) | Un técnico consulta los indicadores | Solo ve los de las incidencias asignadas a sus departamentos (mínimo privilegio, 7.5). Test de integración con dos técnicos de departamentos distintos | Alta |
| RC-01 | Restricción | La solución más sencilla que cumpla los atributos de calidad (enunciado) | Sin librerías nuevas en el frontend ni piezas nuevas en el backend | Alta |
| RC-02 | Restricción | Fronteras entre módulos (ADR-0003) | `search` no lee tablas de otros módulos. Consumir eventos de `lifecycle` y del contexto, y el método paginado de `lifecycle`, amplía lo que permiten ADR-0014 y ADR-0015: se declara en su ADR (sección 8), porque `ModularityTests` no lo detecta (`search` no tiene `allowedDependencies`) | Alta |

**Nota (2026-12-28), sobre RC-01:** los indicadores del operador se guardan 30 s en la memoria de la aplicación, con Caffeine y Spring Cache ([ADR-0033](../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md)).

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [`workspace.dsl`](../architecture/workspace.dsl). El panel vive en la aplicación web y en el módulo `search` del monolito: no cambia ningún contenedor.
- **Flujo actual:** la bandeja pide a `search`, y `search` pide a `incidents` los candidatos de la página, a `lifecycle` los ID de un departamento y a `urbancontext` qué ID de un lote son de un distrito. El mapa (PR #181) pide a `incidents` una proyección acotada.
- **Dependencias:**
  - PR #181 (endpoint del mapa) y ADR-0016;
  - DD-001: UUID de la incidencia, foto del contexto en el monolito y reenvío periódico del registro de eventos;
  - DD-004: qué es una incidencia normalizada y cómo se cuentan los reportes;
  - DD-007: SLO del mapa y de las lecturas, y el kit de k6;
  - maqueta del panel de Fernando (#204, #201).

## 6. Alternativas consideradas

Hay tres decisiones: cómo se calculan los indicadores, cómo se pinta el mapa y cómo se dibujan las gráficas.

### 6.1. Cálculo de los indicadores

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | **Consulta directa a través de las fachadas:** `incidents` agrupa por estado, categoría y prioridad; `lifecycle` calcula los tiempos; `urbancontext` da el distrito | Sin datos duplicados; siempre al día | El distrito y el tiempo de resolución necesitan juntar datos de dos módulos por incidencia. ADR-0015 prohíbe pedir a `urbancontext` todos los ID de un distrito. Para 100.000 incidencias habría que pasar listas de ID enormes entre módulos | ADR-0015; el filtro por distrito de la bandeja ya da páginas parciales por esta razón (spec `search/007`) |
| B | **Vista materializada** en PostgreSQL que junta `incidents`, `status_changes` y `urban_contexts`, refrescada cada minuto | Consultas rápidas; poco código | Una migración de `search` que lee tablas de tres módulos: rompe ADR-0003 y se rompe si otro cambia su esquema. Con el DD-001, el contexto sale del monolito. El refresco completo crece con los datos | Ninguna medición |
| C | **Tabla de resumen propia de `search`** (`incident_facts`), una fila por incidencia, alimentada por los eventos de dominio (ADR-0004) | Respeta las fronteras: `search` solo lee lo suyo. Los indicadores son un `GROUP BY` sobre una tabla con índices pensados para ellos. Sirve igual con el DD-001 y el DD-004 | Datos duplicados a propósito y con unos segundos de retraso. Hay que ampliar cuatro eventos de otros módulos y rellenar la tabla con las incidencias que ya existen | El registro de eventos y los consumidores idempotentes ya funcionan (auditoría, notificaciones, duplicados) |

**Criterios de comparación:** respetar las fronteras (RC-02), la latencia con volumen (RQ-02), la frescura (RQ-03), el coste de construirlo y que encaje con el DD-001 y el DD-004.

**Elección propuesta:** **C.** Es la única que cumple a la vez RC-02 y RQ-02. A sirve para recuentos por estado o categoría, pero no para el distrito ni el tiempo de resolución sin listas de ID sin límite. B es la más rápida de construir, pero ata `search` al esquema de tres módulos y deja de funcionar cuando el contexto salga del monolito. El retraso de C se muestra en pantalla (fecha de los datos) y se acepta para un panel de gestión, no de alertas.

### 6.2. Representación del mapa

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | **Puntos de la zona visible con límite** (PR #181), pintados como círculos en un lienzo (`preferCanvas` y `CircleMarker` de Leaflet) | Ya está construido en el backend. Leaflet pinta miles de círculos en lienzo sin problema. Sin dependencias nuevas | Con muchas incidencias juntas, los puntos se solapan. Si hay más de 500, el usuario tiene que acercarse o filtrar (`truncated`) |
| B | **Agrupación en el cliente** con `leaflet.markercluster` | Agrupa los puntos cercanos con su número | Una dependencia nueva que hay que integrar con `react-leaflet` 5. No resuelve el límite de puntos del servidor |
| C | **Agrupación en el servidor** por celdas (recuento por cuadrícula según el zoom) | Muestra cuántas hay aunque sean miles; respuesta pequeña | Un endpoint y una consulta nuevos, y otra excepción al cursor. Más trabajo para Juanjo, que ya está cargado |

**Elección propuesta:** **A.** Con el límite de 500 puntos, los círculos en lienzo bastan y no añaden nada. Para que no se pierda información: el aviso de `truncated` y los indicadores de la misma zona, que sí cuentan todas. **Se reconsideraría C** si el experimento 3 o el 4 muestran que `truncated` sale en la mayoría de las vistas de trabajo o que el mapa supera su SLO.

### 6.3. Gráficas de los indicadores

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | **Componentes propios:** tarjetas con cifras, barras horizontales en CSS y una línea en SVG para la evolución semanal | Sin dependencias; con los estilos y la accesibilidad de la guía visual | Hay que escribirlos y probarlos. Solo para gráficas sencillas |
| B | **Una librería de gráficas** (Recharts, Chart.js…) | Muchas gráficas hechas, con interacción | Dependencia nueva (necesita ADR); más peso en el móvil; hay que adaptarla a la guía visual |

**Elección propuesta:** **A.** Los indicadores son pocos y sencillos: cifras, barras por categoría o distrito y una serie semanal. Si hacen falta gráficas más ricas, se reconsidera B con su ADR.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** sin cambios.
- **Contenedores (L2):** sin cambios. El panel es una pantalla de la aplicación web y unos endpoints del monolito.
- **Componentes (L3):** `search` gana el proyector de la tabla de resumen y el servicio de indicadores. `incidents`, `lifecycle` y el dueño de la foto del contexto publican los eventos que necesita (7.2).

```mermaid
flowchart LR
    W[Panel de operación<br/>indicadores · mapa · bandeja] -->|GET /search/indicators| S[search]
    W -->|GET /search/map-incidents<br/>PR #181| S
    W -->|GET /search/incidents<br/>RF07| S
    I[incidents] -- IncidentCreated<br/>+ categoría --> P[Proyector de search]
    L[lifecycle] -- IncidentStatusChanged<br/>IncidentPriorityChanged --> P
    C[foto del contexto<br/>DD-001] -- IncidentContextResolved<br/>distrito --> P
    P --> F[(incident_facts<br/>tabla de search)]
    S --> F
    S -->|fachada, mapa| I
```

**Pantallas** **[Propuesta]**

- **`/panel`** (nueva, primera pantalla del `OPERATOR` y del `TECHNICIAN`): barra de filtros, tarjetas de indicadores, el mapa y, al lado, la lista de lo que hay en la zona. Sigue la maqueta de #204.
- **`/map`**: el mapa a pantalla completa, con los mismos filtros.
- **`/inbox`**: la bandeja de siempre.
- **Filtros compartidos en la URL** (`?statuses=…&categoryId=…&createdFrom=…&createdTo=…&districtId=…`, con los mismos nombres que la API): las tres pantallas los leen y los escriben. El panel envía siempre `statuses` explícitos, porque sin valor significan cosas distintas en la bandeja y en el mapa, y el mapa oculta el filtro de departamento, que no admite; así que se conservan al ir al detalle y volver, se pueden compartir y sobreviven a una recarga (V1-07).
- **En el móvil (360 px)**, el panel alterna "Indicadores", "Mapa" y "Lista" con pestañas, en vez de ponerlos lado a lado.

> Nota (2026-12-29, spec `frontend/021`): el panel lleva dentro el mapa y, al lado, la lista de lo que se ve en la zona. La bandeja completa se abre con "Ver en la bandeja" y los mismos filtros. En el móvil son dos pestañas, "Indicadores" y "Mapa y lista", porque la lista depende de la zona del mapa.
- **Mapa:**
  - pide `limit=500` cuando el mapa deja de moverse (`moveend`), nunca durante el movimiento, y descarta la respuesta si ya hay otra petición más nueva;
  - por debajo de un zoom mínimo, la zona supera los 0,5° y no se consulta: se pide acercar el mapa;
  - color por prioridad y forma o borde por estado, con leyenda; nunca solo el color;
  - al pulsar un punto, ficha corta (título, estado, prioridad, categoría, fecha) y "Ver detalle".

### 7.2. Interfaces y contratos

**Mapa:** el de la PR #181, sin cambios. Cuando la tabla de resumen tenga el distrito, se puede añadir `districtId` al mapa sin romper el contrato (Q-4).

**Indicadores** **[Propuesta]**

`GET /api/v1/search/indicators`, roles `OPERATOR`, `TECHNICIAN` y `ADMIN`.

| Parámetro | Semántica |
|---|---|
| `createdFrom`, `createdTo` | Obligatorios. Fechas `YYYY-MM-DD` inclusivas en `Europe/Madrid`, como la bandeja. Como máximo 366 días |
| `statuses`, `categoryId`, `priority` | Opcionales, con el mismo significado que en la bandeja |
| `districtId` | Opcional. El `externalId` del distrito, como en la bandeja |
| `departmentId` | Opcional. Para `OPERATOR` y `ADMIN`, filtra por el departamento asignado. Para `TECHNICIAN`, tiene que ser uno de los suyos (si no, 403) y reduce su ámbito a ese departamento; sin él, cuentan todos los suyos. Nunca amplía el ámbito (7.5) |
| `series` | Opcional, `WEEK`: añade la evolución semanal (RF17). Como máximo 53 puntos |

Respuesta:

```json
{
  "scope": { "createdFrom": "2026-11-01", "createdTo": "2026-11-26", "districtId": "1", "filters": {} },
  "dataAsOf": "2026-11-26T19:10:04Z",
  "totals": { "reports": 24, "incidents": 18, "open": 12, "inResolution": 6, "resolved": 4, "closed": 2, "rejected": 1 },
  "byStatus": [ { "status": "REPORTED", "count": 5 } ],
  "byCategory": [ { "categoryId": 3, "count": 7 } ],
  "byPriority": [ { "priority": "HIGH", "count": 4 } ],
  "byDistrict": [ { "districtId": "1", "count": 9 } ],
  "resolutionTime": { "medianHours": 41.5, "p90Hours": 120.0, "sampleSize": 6 },
  "series": [ { "weekStart": "2026-11-02", "created": 6, "resolved": 3 } ]
}
```

- **Sin paginar, pero acotado:** cada grupo tiene como mucho tantos elementos como estados, categorías, prioridades o distritos hay (catálogos cerrados, decenas), y la serie como mucho 53 puntos. Es la regla de la Q-3 del DD-001 (decidida por el equipo): los grupos acotados y los catálogos cerrados no se paginan, y su tamaño máximo se documenta en el contrato.
- **`dataAsOf`:** el instante del último evento aplicado en la tabla de resumen. La pantalla muestra "Datos actualizados hace …".
- **`reports` frente a `incidents`:** hasta el DD-004 valen lo mismo. Con el DD-004, `incidents` cuenta las incidencias operativas y `reports` los reportes de los ciudadanos (Q-2).
- **`inResolution`:** `ASSIGNED` e `IN_PROGRESS`. **`open`:** `REPORTED`, `VALIDATED` y `REOPENED`.
- **Tiempo de resolución:** de la creación al primer `RESOLVED`, en horas, solo de las incidencias resueltas en el periodo. Se dan la mediana y el p90, nunca la media (temario, DD-007).
- **Errores:** ProblemDetail como siempre. 422 `VALIDATION_ERROR` con fechas ausentes, invertidas o un rango de más de 366 días, o con un filtro de catálogo inválido; 401 y 403 como la bandeja.
- Contrato en `docs/api/openapi.json` y `OpenApiContractTest`, como todo el monolito.

**Eventos que necesita la tabla de resumen** **[Propuesta, a acordar con sus dueños]**

| Evento | Dueño | Cambio | Para qué |
|---|---|---|---|
| `IncidentCreated` | `incidents` (Fernando) | Añadir `categoryId` (la prioridad siempre es nula al crear) | Crear la fila con su categoría |
| `IncidentStatusChanged` | `lifecycle` (José) | Ninguno | Estado actual y fechas de resolución y cierre |
| `IncidentPriorityChanged` (nuevo) | `lifecycle` (José) | Publicarlo junto al `AuditableAction` que ya existe | Prioridad actual |
| Evento de asignación (nuevo, de la #225) | `lifecycle` (José) | El que publica la #225 al asignar, con `incidentId`, `departmentId` y `occurredAt` | Departamento de la incidencia, para el alcance del técnico (7.5) |
| `IncidentContextResolved` (nuevo) | quien guarde la foto del contexto (Juanjo, DD-001 y DD-002) | `incidentId` y `districtId` cuando la foto se guarda | Distrito de la incidencia |
| Unión y separación de reportes | `incidents` (Fernando, DD-004) | Lo que decida el DD-004 | Número de reportes por incidencia |

Son eventos internos del monolito (ADR-0004), no los que salen hacia otros servicios (DD-001, 7.2).

### 7.3. Modelo y gestión de datos

**Tabla `incident_facts`, de `search`** **[Propuesta]**

| Columna | Tipo | Notas |
|---|---|---|
| `incident_id` | `bigint`, clave primaria | Id de la incidencia, sin clave ajena (ADR-0003) |
| `category_id` | `bigint`, nulo | Sin categoría está permitido |
| `status` | `varchar(20)` | Estado actual |
| `priority` | `varchar(20)`, nulo | Prioridad actual |
| `district_id` | `varchar(200)`, nulo | Nulo hasta que llega el contexto |
| `report_count` | `integer`, por defecto 1 | Para el DD-004 |
| `created_at` | `timestamptz` | Creación de la incidencia |
| `first_resolved_at`, `closed_at` | `timestamptz`, nulos | Para el tiempo de resolución |
| `department_id` | `bigint`, nulo | Departamento asignado. Nulo hasta que se asigna |
| `status_at`, `priority_at`, `district_at`, `department_at` | `timestamptz`, nulos | Instante del último evento aplicado a cada dato, para ordenar cada uno por separado (7.4) |
| `last_event_at` | `timestamptz` | Instante del último evento aplicado a la fila, solo para `dataAsOf` |

- **Índices iniciales:** `(created_at)` y `(district_id, created_at)`. Los demás, como `(department_id, created_at)` para el alcance del técnico, solo si el experimento 4 los justifica con `EXPLAIN (ANALYZE, BUFFERS)`.
- **Datos mínimos:** ni autor, ni texto, ni coordenadas, ni UUID. La fecha y el distrito de una incidencia se tratan como datos personales (DD-001), así que solo los lee el personal a través de los indicadores agregados.
- **Con el DD-004:** la clave es la incidencia operativa. Al unir, la absorbida se borra de la tabla y su número de reportes se suma a la que queda; al separar, se crea la fila de la nueva y se resta en la original (Q-2).
- **Migración de Flyway de `search`:** `V<fecha>__search_create_incident_facts.sql`.
- **Relleno inicial:** una tarea de `search` que recorre las incidencias existentes a través de las fachadas públicas (paginada) y rellena la tabla una vez. Las fechas de resolución y cierre las da un método paginado de `lifecycle` (lo añade José). No se usa SQL sobre tablas ajenas.
- **Datos del experimento 4:** la carga masiva por SQL de José se salta los eventos. Al terminar la carga se lanza el relleno inicial, que es de `search` (R-2).

### 7.4. Fallos, concurrencia y resiliencia

- **Entrega al menos una vez y desordenada:** el proyector es idempotente. Cada evento actualiza solo su dato, y solo si su instante es posterior a la fecha de ese dato (`status_at`, `priority_at`, `department_at` o `district_at`). Así, un cambio de estado que llega tarde no se descarta por haber llegado antes uno de prioridad más nuevo. Los eventos repetidos no cambian nada.
- **El proyector falla o la aplicación se para:** la publicación queda incompleta en el registro de eventos y se reenvía (al arrancar y, con el DD-001, cada 15 s lo que lleva más de 30 s pendiente). Mientras tanto, `dataAsOf` se queda atrás y la pantalla lo dice.
- **Incidencia sin fila todavía** (el evento no ha llegado): no aparece en los indicadores, pero sí en el mapa y la bandeja, que leen de `incidents`. Es el retraso aceptado en RQ-03.
- **Sin distrito todavía:** cuenta en los totales y en "Sin distrito", no en ningún distrito, igual que en la bandeja (spec `search/007`, criterio 6).
- **En el frontend:** cada parte del panel carga y falla por su cuenta (RQ-04). Las teselas de OpenStreetMap que no cargan muestran un aviso y no impiden ver los puntos ni la lista.
- **Lecturas concurrentes:** el panel solo lee. Las respuestas que llegan tarde a la pantalla se descartan si ya hay una petición más nueva.

### 7.5. Seguridad

- Los tres endpoints exigen `OPERATOR`, `TECHNICIAN` o `ADMIN` con `requireAnyRole`, como la bandeja (sin Spring Security, ADR-0001).
- El mapa y los indicadores no exponen datos de los ciudadanos: ni autor, ni descripción, ni fotos.
- **Qué indicadores ve cada miembro del personal (Q-3, decidido por el equipo):**
  - `OPERATOR` y `ADMIN` ven todos. Cómo se combinan los roles de una misma persona queda alineado con lo que decida la #265.
  - El `TECHNICIAN` solo ve los de las incidencias asignadas **ahora** a alguno de sus departamentos. El servidor aplica ese ámbito siempre y ningún parámetro lo amplía.
- **El permiso no sale de la tabla de resumen.** El `department_id` de `incident_facts` llega por evento y puede ir atrasado: tras una reasignación de A a B, la tabla podría seguir contando la incidencia para A. Por eso, para el técnico, `search` toma el ámbito de las fuentes vigentes en cada petición:
  - sus departamentos, de `identity` (la relación entre técnicos y departamentos de la #225);
  - las incidencias asignadas ahora a cada uno, con `lifecycle.AssignmentService.incidentIdsAssignedTo`, que ADR-0014 ya permite a `search` (sin ciclos ni repositorios ajenos);
  - y agrega solo esas filas de `incident_facts`. La tabla aporta los datos de cada incidencia, nunca el permiso. Su `department_id` solo se usa para el filtro `departmentId` del operador y del administrador.
- **Casos del técnico:**
  - sin departamento: indicadores a cero (200);
  - con varios: la unión de todos;
  - `departmentId` que no es suyo: 403 `FORBIDDEN`, como al aceptar en la #225;
  - si no se pueden resolver sus departamentos o sus asignaciones: la petición falla (500 `INTERNAL_ERROR`) y no se devuelve ningún agregado, ni parcial ni sin filtrar.
- Coordinado con la restricción solicitada en la PR #181. La matriz de permisos del mapa sigue abierta en la #265 y este DD no la cambia.

### 7.6. Operación y despliegue

- Sin contenedores ni servicios nuevos: endpoints del monolito y una pantalla de la aplicación web.
- **Métricas** (con el DD-007): latencia de `map-incidents` y de `indicators` por Micrometer; retraso de la tabla de resumen (`now - dataAsOf`) como métrica propia; porcentaje de respuestas del mapa con `truncated`.
- **Reversión:** la tabla de resumen se puede vaciar y volver a rellenar sin tocar otros módulos.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Tabla de resumen de `search` alimentada por eventos | Indicadores rápidos sin romper las fronteras | Datos duplicados con unos segundos de retraso; ampliar cuatro eventos | Sí: patrón de modelo de lectura en `search`, los eventos nuevos y la ampliación de lo que `search` puede usar de `lifecycle` y del contexto (revisa ADR-0003, ADR-0004, ADR-0014 y ADR-0015) |
| Mapa con los puntos acotados de la PR #181, en lienzo | Sin trabajo extra en el backend ni dependencias | Puntos solapados; aviso de truncado | No: ya lo cubre ADR-0016 |
| Gráficas con componentes propios | Sin dependencias | Solo gráficas sencillas | No |
| Indicadores sin cursor, con grupos acotados | Una sola petición | Excepción a la paginación, justificada por el tamaño fijo | Coherente con la Q-3 del DD-001 (decidida): catálogos cerrados y grupos acotados no se paginan |
| Filtros en la URL, compartidos por panel, mapa y bandeja | Se conservan al volver y al recargar | Mantener un esquema de filtros común en el frontend | No |

## 9. Plan de implementación y migración

Ordenado por las etapas de `docs/reparto.md`:

1. **Etapa 2 (v0.2.0):** pantalla `/map` con el endpoint de la PR #181 (V1-01) y filtros de la bandeja en la URL (V1-07). Cada una con su spec de `frontend`, MSW y sus tests. No necesita nada de este DD salvo el contrato ya acordado.
2. **Etapa 3:** experimento 3 (pico de altas con lecturas del mapa) sobre la etiqueta congelada.
3. **Etapa 4, cuando el DD tenga sus ADR:**
   1. ampliar los eventos con sus dueños (Fernando, José y Juanjo), cada uno en su PR;
   2. tabla `incident_facts`, proyector y relleno inicial (spec `search/0xx`);
   3. endpoint de indicadores y su contrato;
   4. pantalla `/panel` con las tarjetas, las barras y la serie;
   5. adaptación al DD-004 (`reports` frente a `incidents`) cuando esté implementado.

**Dependencias:** PR #181 fusionada; #225 (relación entre técnicos y departamentos, y evento de asignación) para el alcance del técnico; ADR del DD-001 (UUID, reenvío periódico, foto del contexto); DD-004 aceptado para el paso 3.5. **Impacto en versiones anteriores:** ninguno. La bandeja y el mapa no cambian de contrato y los eventos solo ganan campos.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba/experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| RF08, RQ-04, RQ-06 | Tests de la pantalla: consulta en `moveend`, zoom mínimo, `truncated`, ficha y fallo del mapa con la lista disponible | Vitest + Testing Library + MSW, 360 px | Todos los criterios de la spec | Tests en el CI |
| RF15, RF17 | Integración del endpoint con incidencias en varios estados, distritos y fechas | Testcontainers (`postgres:16`) | Los recuentos y la mediana cuadran con los datos de prueba | Tests en el CI |
| RQ-07 | Integración del endpoint con dos técnicos de departamentos distintos, uno sin departamento, un `departmentId` ajeno y una reasignación de A a B con el evento del proyector retrasado y repetido. Se comprueban totales, todos los grupos y la serie | Testcontainers, con `identity` y `lifecycle` a través de sus fachadas | Ninguna incidencia fuera del ámbito vigente cambia ningún agregado visible; 403 con el filtro ajeno; ceros sin departamento | Tests en el CI |
| RQ-03 | Evento repetido, desordenado y retrasado; relleno inicial | Testcontainers | La fila final es la misma en todos los casos | Tests en el CI |
| RQ-01 | Experimento 3: pico de altas mientras muchos usuarios consultan el mapa | Máquina de medición, base precargada, tres repeticiones | p95 ≤ 800 ms del mapa (propuesta) | Informe de k6 |
| RQ-02 | Experimento 4: indicadores con 10.000 y 100.000 incidencias, antes y después de índices | Base precargada por SQL | p95 ≤ 500 ms (propuesta) y planes de ejecución | Informe y `EXPLAIN` |
| RC-02 | `ModularityTests` | CI | `search` no usa clases internas de otros módulos | CI en verde |

En local se puede validar todo salvo el comportamiento con la red y los recursos de AWS, que se mide al desplegar.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | Un retraso de segundos en los indicadores es aceptable para el personal | Si no, haría falta consulta directa (6.1 A) con sus límites | Decidido por el equipo: es aceptable (Q-1, sección 12) |
| H-2 | Hipótesis | 500 puntos en lienzo se pintan con fluidez en un móvil medio | Si no, bajar el límite por defecto o agrupar (6.2 C) | Prueba manual en móvil y experimento 3 (Javi) |
| R-1 | Riesgo | Ampliar eventos de tres módulos depende de tres personas con mucha carga | Retrasa los indicadores | Cambios pequeños y en PR separadas; se pide pronto (Javi) |
| R-2 | Riesgo | La carga por SQL del experimento 4 no rellena `incident_facts` | Indicadores vacíos o falsos al medir | Acordado con José: al terminar la carga se lanza el relleno de `search` (Javi y José) |
| R-3 | Riesgo | El DD-004 cambia lo que es "una incidencia" después de implementar el panel | Recuentos que cambian de significado | Contrato con `reports` e `incidents` desde el principio (Javi y Fernando) |
| Q-2 | Pregunta (equipo) | Con el DD-004, ¿los indicadores cuentan incidencias operativas, reportes o los dos? ¿Cómo se cuentan las separaciones? | Contrato de `totals` | Con Fernando (Q-3 del DD-004) |
| R-4 | Riesgo | `incidentIdsAssignedTo` devuelve todos los ID de un departamento (deuda D-L8) | Con muchos casos asignados, la consulta del técnico se encarece | Medirlo en el experimento 4; si hace falta, paginarlo con José en `lifecycle` (Javi y José). **Nota (2026-12-28):** medido con 40.013 incidencias asignadas y un año. El p95 es de 436 ms con una petición a la vez y de 1.255 con 4, así que con 4 no cumple los 500 (deuda [D-S6](../specs/search/deuda-tecnica.md)) |
| Q-4 | Pregunta (equipo) | ¿Se añade `districtId` al mapa cuando exista la tabla de resumen? | Cambio compatible del contrato de la PR #181 | Con Juanjo |

## 12. Revisión y resultado

- **Comentarios de revisión:** José (2026-11-27): fecha por dato en `incident_facts` (7.3 y 7.4), método de `lifecycle` para el relleno, relleno tras la carga por SQL (R-2) y propuesta para la Q-3. Nacho (2026-11-27): ampliación de ADR-0014 y ADR-0015 (RC-02 y 8), sin UUID en `incident_facts`, nombres de los filtros en la URL, clave tras el DD-004 y `limit=500`. Fernando aprobó la PR #221.
- **Decisión del equipo (2026-11-30):** Q-3 resuelta. El técnico solo ve los indicadores de su departamento (7.5, RQ-07).
- **Revisión del 2026-11-30:** José aprobó tras ajustar el índice y el evento de asignación. Juanjo pidió separar el permiso de la frescura de la tabla, el contrato de `departmentId` y la prueba de RQ-07 (7.2, 7.5 y 10). Nacho, los mismos puntos más el número de eventos (8), la fecha y el estado.
- **Validación del profesor (1 de diciembre):** le vale HTTP con *outbox*, pide un contenedor para cada base de datos (DD-001) y la entrega final es a principios de enero. No revisa el detalle de cada DD; las demás preguntas las decide el equipo.
- **Q-1, decidida por el equipo:** valen los indicadores con unos segundos de retraso, con la fecha de los datos (`dataAsOf`) a la vista. Se mantiene la elección C de 6.1.
- **Resolución:** revisión del equipo terminada y validado en la sesión del 1 de diciembre.
- **Decisiones registradas:** ninguna todavía. ADR previstos: modelo de lectura de `search` con los eventos nuevos; aceptar ADR-0016 (PR #181).
- **Diferencias observadas tras implementar:** no aplica; implementación pendiente.

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica realizada; ADR enlazados cuando corresponde (los de la sección 8 se escriben ahora, tras la validación del 1 de diciembre).
