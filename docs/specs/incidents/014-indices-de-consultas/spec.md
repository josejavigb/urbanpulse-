---
estado: borrador        # borrador | aprobada | implementada
modulo: incidents
rf: [RF06, RF07, RF08, RF16]
autor: Fernando Pinilla Molina
fecha: 2026-12-04
---

# 014 · Índices de las consultas de incidencias

[#195](https://github.com/josejavigb/urbanpulse-/issues/195) · Q6, con aportación a Q8. Usa los datos de [incidents/010](../010-carga-de-datos-por-sql/spec.md) (#194, PR #252).

## Objetivo

Hoy `incidents` solo tiene un índice: `(reporter_id, created_at desc, id desc)`. La bandeja del personal, el mapa y la búsqueda de duplicados filtran por estado, categoría, prioridad, fecha y coordenadas, sin ningún índice que les ayude. Con 100.000 incidencias o más, recorren la tabla entera.

Esta spec cubre la parte de Fernando en #195:
- **preparar los planes de consulta** de esas operaciones sobre los tamaños de la carga SQL;
- **proponer los índices** que los mejoran, con su migración;
- **demostrar cada índice** con su plan antes y después y con su coste en las escrituras.

Las mediciones con k6 (latencia, throughput, `dropped_iterations` y variabilidad) son de José y dependen del kit #237 y de la etiqueta de la etapa 2. Esta spec le entrega las condiciones y la migración para que mida el antes y el después.

## Alcance

- **Incluye:**
  - el catálogo de consultas que se analizan, con los parámetros representativos de cada una;
  - un script reproducible que ejecuta `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` sobre la base de mediciones restaurada con `scripts/volume-data`;
  - los resultados antes y después para cada tamaño;
  - la migración Flyway con los índices que superan el criterio de aceptación;
  - el coste de esos índices en las escrituras;
  - la deuda y el CHANGELOG.
- **Fuera de alcance:**
  - las mediciones con k6 y el informe de Q6 (José, #237 y #240);
  - las estadísticas agregadas, que no son de `incidents`;
  - cambiar el contrato de la API o los resultados de cualquier consulta;
  - las consultas de otros módulos (asignaciones, avisos, auditoría): si sus planes muestran un problema, se avisa a su dueño.

## Consultas que se analizan

| ID | Operación | Método (`IncidentRepository`) | Quién la usa | Parámetros representativos |
|---|---|---|---|---|
| C1 | Bandeja del personal, primera página y página con cursor | `findStaffCandidates` | P4, `GET /api/v1/search/incidents` | Estados por defecto de cada rol; con y sin categoría y prioridad; rango de 30 días |
| C2 | Mapa por área visible | `findMapCandidates` | P4, `GET /api/v1/search/map-incidents` (ADR-0016) | Caja del centro de Málaga y caja de toda la ciudad; estados abiertos; límite del endpoint |
| C3 | Candidatos a duplicado al crear | `findOpenInBoundingBox` | P4, listener de `IncidentCreated` | Caja de 100 m y ventana de 30 días (`DuplicateDetectionService`) |
| C4 | Mis incidencias con filtros y orden | `findCitizenReports` | P2, `GET /api/v1/incidents?reporter=me` | Ciudadano con muchos reportes; con y sin estado y categoría; los dos órdenes; página profunda con cursor |
| C5 | Adjuntos y comentarios de una incidencia | `AttachmentRepository` y `CommentRepository` | P2 | Incidencia con muchos registros. Ya tienen índice: solo se comprueba que lo usan |

## Diseño

- **SQL real.** Se analiza el SQL que Hibernate genera de verdad (pregunta abierta 1), con los parámetros de la tabla.
- **Script.** `scripts/volume-data/explain.mjs`, junto a la herramienta de la carga:
  - restaura cada tamaño con `volume.mjs restore <N>`;
  - ejecuta cada consulta 3 veces con la caché caliente y descarta la primera;
  - guarda en JSON el plan, el tiempo de planificación y de ejecución, las filas y los buffers;
  - resume en Markdown la mediana, el tipo de nodo principal (`Seq Scan`, `Index Scan`, `Bitmap Heap Scan`) y si hace falta un `Sort` aparte.
- **Tamaños:** 1.000, 10.000, 100.000 y 1.000.000, si la máquina lo permite. Si no, el mayor que quepa, anotado.
- **Resultados:** se guardan en `docs/specs/incidents/014-indices-de-consultas/resultados/`, con la versión, la semilla, el tamaño, el equipo y la configuración de PostgreSQL.
- **Índices candidatos.** Son hipótesis: solo entran en la migración los que superen el criterio 4.
  - `(status, created_at, id)` para C1;
  - un índice parcial sobre `(latitude, longitude)` con `where status not in ('RESOLVED','CLOSED','REJECTED')` para C2 y C3;
  - `(reporter_id, status, created_at desc, id desc)` para C4 si el filtro por estado lo justifica;
  - el orden por prioridad de C1 y C2 (pregunta abierta 2).
- **Escrituras.** Con y sin los índices nuevos, se mide el tiempo de insertar un lote de 10.000 incidencias y el tamaño en disco de cada índice.

## Criterios de aceptación

1. **Reproducible.** **Dado** un tamaño restaurado con `volume.mjs restore <N>`, **cuando** se ejecuta `explain.mjs` dos veces, **entonces** produce el mismo plan para cada consulta y guarda el JSON y el resumen con la versión, la semilla y la configuración. Termina con código distinto de 0 si la base no está verificada.
2. **Línea base.** Antes de la migración hay resultados de C1 a C5 en todos los tamaños que admita la máquina, con la mediana de tres ejecuciones.
3. **Mismos resultados.** **Dada** la migración aplicada, **cuando** se ejecutan C1 a C5 con los mismos parámetros, **entonces** devuelven exactamente las mismas filas y en el mismo orden que antes. Lo comprueba un test de integración con Testcontainers sobre datos de `incidents/010`.
4. **Cada índice se justifica.** Un índice entra en la migración solo si:
   - en el tamaño de 100.000 o superior, el plan pasa de recorrer la tabla a usar el índice, o el tiempo de ejecución mediano baja al menos un 50 %;
   - y el coste en las escrituras queda anotado.

   Los candidatos que no lo cumplen se documentan como descartados, con su plan.
5. **Migración.**
   - Hay una migración nueva `V<yyyyMMddHHmm>__incidents_add_query_indexes.sql`; no se edita ninguna integrada.
   - `./mvnw -B verify` pasa, incluidos `ModularityTests`, `OpenApiContractTest` sin cambios y `VolumeDataIntegrationTest`.
   - `volume.mjs generate` y `verify` siguen funcionando.
6. **Entrega a José.** La spec documenta qué etiqueta, tamaño y orden de aplicación de la migración usa José para medir el antes y el después con k6, sin repetir el trabajo de #237.

## Contrato (ADR-0008)

Sin cambios.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Solo índices, en una migración nueva de `incidents`. Si se acepta la columna de la pregunta abierta 2, también esa columna, rellenada en la propia migración.

## Impacto en otros módulos

- **P4 (Javi):** C1, C2 y C3 son consultas de `incidents` que usa `search`. Si cambia la forma de la consulta (pregunta abierta 3), se le pide revisión.
- **José:** recibe la migración y las condiciones para medir con k6.

## Deuda técnica

Si algún tamaño no cabe en la máquina, o un candidato se descarta por el coste en las escrituras, se anota en `docs/specs/incidents/deuda-tecnica.md` con el tamaño o la condición que permitiría retomarlo.

## Supuestos

- `[CONFIRMADO]` La carga SQL (`scripts/volume-data`) genera de 1.000 a 1.000.000 de incidencias con un año de historia y restaura una base de mediciones aparte (`urbanpulse_bench`).
- `[CONFIRMADO]` Las consultas C1 y C2 usan filtros opcionales con la forma `(:hasX = false or ...)` y ordenan por una expresión `CASE` de prioridad.
- `[INFERIDO]` Con filtros opcionales escritos así, PostgreSQL puede elegir un plan genérico que no aproveche los índices después de varias ejecuciones de la misma sentencia preparada. Lo comprueba el script ejecutando cada consulta como sentencia preparada.

## Preguntas abiertas

1. **De dónde sale el SQL que se analiza.**
   - **A (recomendada):** capturar el SQL que genera Hibernate en un test de integración y guardarlo como fichero del script. Es exactamente lo que ejecuta la aplicación.
   - **B:** escribir a mano un SQL equivalente. Es más legible, pero puede no coincidir con el real.
2. **Orden por prioridad en C1 y C2.**
   - **A (recomendada):** una columna generada `priority_rank smallint generated always as (...) stored` y ordenar por ella. Permite un índice compuesto que sirve el orden sin `Sort`.
   - **B:** un índice de expresión con el mismo `CASE`. Es frágil, porque tiene que coincidir carácter a carácter con lo que genera Hibernate.
   - **C:** dejar el orden como está e indexar solo los filtros.
3. **Filtros opcionales de C1 y C2.**
   - **A (recomendada):** si el script confirma el plan genérico, reescribir esas consultas con `Specification`, como ya hace C4, para que solo lleguen a PostgreSQL los filtros presentes. Sin cambiar resultados ni contrato, y con la revisión de Javi.
   - **B:** no tocar las consultas y limitarse a los índices.
4. **Enlace con la issue.**
   - **A (recomendada):** `Refs #195`, porque la issue se cierra con las mediciones de José.
   - **B:** `Closes #195`.
