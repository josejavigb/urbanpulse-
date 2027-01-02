# Experimento 4 · Volumen de datos

**Responsables:** Fernando (mediciones e índices) y José (carga por SQL y análisis de `inbox_department`, #229) · **Issues:** #195 y #229 · **Estado:** medido, 24 repeticiones sobre `v0.2.1` entre el 30 y el 31 de diciembre de 2026

Carga de datos: spec [`incidents/010`](../specs/incidents/010-carga-de-datos-por-sql/spec.md) · Plantilla: [plantilla común](plantilla-experimento.md)

## 1. Pregunta

¿Cómo cambian las operaciones al pasar de 1.000 a 1.000.000 de incidencias, y qué aportan los índices de la 014? (El profesor lo quiere sobre todo de volumen, validación del 1 de diciembre.)

Lo decide el SLO de cada operación del DD-007 (7.2), el de su grupo: lectura 200/500/1.000 ms (p50/p95/p99), mapa y escritura 300/800/1.500 ms. Además, la regla de decisión de la spec [`incidents/014`](../specs/incidents/014-indices-de-consultas/spec.md) (criterio 4): un índice se justifica si, con 100.000 incidencias o más, el plan pasa de recorrer la tabla a usar el índice o el tiempo mediano baja al menos un 50 %, y el coste en las escrituras queda anotado. Aquí se mide si lo sigue cumpliendo de punta a punta, con k6, y no solo en PostgreSQL.

## 2. Diseño

- **Máquina:** el experimento se mide entero en una sola máquina, la de Fernando (#369; acordado con José en #195). AMD Ryzen 7 5825U, 8 núcleos y 16 hilos, 31,4 GB de RAM, disco SSD NVMe de 1 TB, Windows 11 Pro 10.0.26300, Docker Desktop 28.5.2 con Docker Compose 2.40.3. Docker ve 16 CPU y unos 15,3 GiB de memoria (el límite de WSL2), sin límites por contenedor. k6 es `grafana/k6:1.2.2`, en contenedor y en la misma máquina que la aplicación. Es un portátil: se mide enchufado, en modo de máximo rendimiento y con lo demás cerrado. Las conclusiones valen para esta máquina.
- **Modelo:** cerrado (`constant-vus`), 10 VUs con *pacing* de 1 s, como el experimento 1: poca concurrencia, para medir el coste de cada consulta y no la saturación (eso es el experimento 2). Cada operación va en su propia ejecución de k6, con reposo antes.
- **Tamaños:** 1.000, 10.000, 100.000 y 1.000.000 de incidencias, cada uno con su plantilla `urbanpulse_ref_<N>` y su huella de `dataset_info`.
- **Condiciones:**

  | Condición | Qué cambia en la base | Operaciones que mide | Por qué |
  |---|---|---|---|
  | `base` | Nada: la aplicación tal cual, con los índices de la 014 | Las 14: C1 (4), C2 (2), C4 (3), C5 (4) y `create_incident` | Es el estado normal en cada tamaño |
  | `sin-indices` | Borra, después de restaurar la base y antes de arrancar el backend, los tres índices de `V202612051820__incidents_add_query_indexes.sql` (`priority_rank` se queda; `incidents_reporter_created_idx` no se toca) | Las 7 que esos índices pueden cambiar: `inbox_default`, `inbox_filtered`, `inbox_cursor`, `inbox_department`, `map_center`, `map_city` y `create_incident` | C1 y C2 son las que usan esos índices, y `create_incident` es lo que cuestan en las escrituras. `inbox_department` va en las dos (es el peor caso de D-L8, de José, #229). C4 y C5 no se miden aquí: usan índices que esta condición no toca (ver abajo) |

  En las dos se siembran los adjuntos y comentarios de C5 (`seedC5`), porque las plantillas los traen vacíos. Se hace también en `sin-indices`, aunque no mida C5, para que la única diferencia entre condiciones sean los índices.

  **Por qué `sin-indices` no mide C4 ni C5.** `explain.mjs --phase despues` y `--phase sin-indices` dan el mismo plan para C4 y C5 en 100.000 y en 1.000.000 (mediana de tres ejecuciones, 2026-12-19, esta máquina). Lo que cambia es C1, C2 y C3:

  | Consulta | Tamaño | `despues` (con índices) | `sin-indices` |
  |---|---|---|---|
  | C1 bandeja, primera página (plan a medida) | 100.000 | Index Scan `incidents_open_priority_rank_created_idx`, 0,26 ms | Seq Scan + Sort, 35 ms |
  | | 1.000.000 | Index Scan (el mismo), 1,9 ms | Seq Scan + Sort, 234 ms |
  | C2 mapa, toda la ciudad | 100.000 | Index Scan (el mismo), 1,3 ms | Seq Scan + Sort, 59 ms |
  | | 1.000.000 | Index Scan (el mismo), 0,9 ms | Seq Scan + Sort, 291 ms |
  | C3 duplicados | 100.000 | Bitmap Heap Scan, 0,22 ms | Seq Scan, 24 ms |
  | | 1.000.000 | Bitmap Heap Scan, 0,83 ms | Seq Scan, 131 ms |
  | C4 mis incidencias (6 formas) | 100.000 y 1.000.000 | Index Scan `incidents_reporter_created_idx`; en 100.000 dos formas (con cursor, y con estado y categoría) y en 1.000.000 una (con estado y categoría) hacen Bitmap Heap Scan + Sort sobre el mismo índice. De 0,08 a 0,23 ms | El mismo nodo e índice en cada forma, de 0,06 a 0,24 ms |
  | C5 adjuntos y comentarios (cuatro formas) | 100.000 y 1.000.000 | Index Scan `attachments_incident_created_idx` y `comments_incident_created_idx`, de 0,05 a 0,87 ms | El mismo nodo e índice, de 0,05 a 0,57 ms |

  Las diferencias de C4 y C5 entre fases (menos de 1 ms) son ruido de la medida, no un cambio de plan. Dos casos con índices que no mejoran, ya conocidos de la 014: C2 del centro con filtros en 1.000.000 (Bitmap Heap Scan 216 ms frente a Seq Scan 156 ms, D-26) y los planes genéricos de C1 con filtro o cursor (hasta 455 ms con índices, D-27). Los planes genéricos no los usa la aplicación con la configuración por defecto.

  **El mapa de esta tabla no es el que mide k6.** Los `EXPLAIN` de C2 piden solo los cinco estados abiertos. k6 no envía filtro de estado, y entonces `IncidentMapService` pide **todos** los estados. Por eso estas filas de C2 no dicen qué índice usan `map_center` y `map_city`. Lo que hay sobre el mapa con todos los estados está en la sección 4, "Planes de consulta". En C1 la diferencia es menor: el `EXPLAIN` pide `REPORTED`, `VALIDATED` y `ASSIGNED`, y el operador de k6, solo los dos primeros; todos son estados abiertos.
- **Operaciones** (k6, etiqueta `operation`):
  - C1, bandeja del personal: `inbox_default`; `inbox_filtered` (categoría, prioridad y 30 días); `inbox_cursor` (segunda página); `inbox_department` (con `departmentId`, el departamento con más asignaciones activas: el peor caso de D-L8, **de José, #229**).
  - C2, mapa con límite de 500: `map_center` (caja del centro) y `map_city` (toda la ciudad).
  - C4, mis incidencias: `mine_filtered_desc` y `mine_filtered_asc` (con estado y categoría) y `mine_deep` (una página profunda).
  - C5, adjuntos y comentarios de la incidencia sembrada: `attachments_first`, `attachments_cursor`, `comments_first`, `comments_cursor`.
  - `create_incident`, como en el experimento 1: lo que cuestan los índices en las escrituras.
  - C3 (duplicados) solo con `EXPLAIN`: lo calcula un *listener* asíncrono y no hay una petición que medir.
- **Dos fuentes, dos preguntas:** k6 da el tiempo de punta a punta (p50, p95 y p99) y `explain.mjs` el plan de C1 a C5 (`EXPLAIN (ANALYZE, BUFFERS)`, mediana de tres ejecuciones tras una de calentamiento), con plan a medida y genérico en C1 y C2.
- **C5 con siembra fija:** la siembra es la misma de `explain.mjs` (2.000 adjuntos y 2.000 comentarios en la incidencia de C5, y 20 en cada una de las 5.000 primeras). Como no depende del tamaño, se espera un resultado plano entre tamaños y entre condiciones. Es una comprobación de que el índice de C5, que ya existía, sigue funcionando, no un resultado a explicar.
- **Fases:** calentamiento de 30 s y medida de 2 min por operación. Cada operación dura unos 195 s (156 s de k6 y el resto de reposo, arranque del contenedor de k6 y preparación) y cada repetición añade 62 s para restaurar la base, prepararla y arrancar el backend (medidos con 1.000 incidencias y el experimento 1).
- **Repeticiones:** tres por tamaño y condición: 24 repeticiones. Duración (cálculo):
  - `base`: 14 × 195 s + 62 s = 2.792 s (46 min 32 s) por repetición.
  - `sin-indices`: 7 × 195 s + 62 s = 1.427 s (23 min 47 s) por repetición.
  - Por tamaño: (2.792 + 1.427) s × 3 repeticiones = 12.657 s. Con los cuatro tamaños: 12.657 s × 4 = 50.628 s.
  - Restauraciones de la plantilla: 2,0 s (1.000) y 10,7 s (10.000), medidas en las pruebas del 2026-12-18, y 8,1 s (100.000) y 28,2 s (1.000.000), medidas el 2026-12-19. Suman 49,0 s entre los cuatro tamaños; con 6 repeticiones por tamaño (3 por condición × 2 condiciones), 49,0 s × 6 = 294 s. Los 62 s por repetición ya incluyen una restauración de 1.000 (2 s), así que este total se pasa en unos 48 s como mucho.
  - **Total: 50.628 s + 294 s = 50.922 s, unas 14 h 9 min** de medida, frente a las 19 h con las dos condiciones completas.
  - Nota: `mine_deep` baja hasta 1.000 filas o hasta las que tenga el ciudadano, así que su profundidad depende del tamaño de la base (con pocas incidencias por ciudadano, como en 1.000, baja solo unas filas; con 1.000.000, llega a 1.000). Con paginación por cursor no debería cambiar el coste de la página, porque la consulta empieza en el cursor y no recorre lo anterior; los datos lo dirán.
- **Aplicación medida:** la de `v0.2.0`. La etiqueta `v0.2.1` solo añade este kit (`scripts/`, `docs/` y `CHANGELOG.md`), y `git diff v0.2.0 v0.2.1 -- src frontend` está vacío. Los tokens se firman con `JWT_SECRET` (HS256), como en `v0.2.0`.
- **Qué cambia la condición en la base** queda en `meta.json` (`databaseChanges`): los índices borrados y la siembra de C5.

## 3. Cómo reproducirlo

Desde la raíz del repositorio, sobre la etiqueta `v0.2.1`, con Docker en marcha. En Git Bash de Windows, `run.sh` ya exporta `MSYS_NO_PATHCONV=1`.

```bash
git switch --detach v0.2.1
git diff v0.2.0 v0.2.1 -- src frontend        # vacío: la aplicación es la de v0.2.0
docker compose up -d && docker compose --profile observability up -d

# Plantillas con el volume-data de esta etiqueta (scriptVersion 2); ./mvnw clean antes, para que el esquema sea el de la etiqueta
./mvnw clean
for N in 1000 10000 100000 1000000; do node scripts/volume-data/volume.mjs generate --size $N; done

# Plan de cada consulta (C1 a C5), con y sin índices
for N in 1000 10000 100000 1000000; do
  node scripts/volume-data/explain.mjs --size $N --phase despues --writes
  node scripts/volume-data/explain.mjs --size $N --phase sin-indices
done

# k6 de punta a punta: tres repeticiones por tamaño y condición
export JWT_SECRET="$(openssl rand -base64 48)"   # el mismo para todo el ensayo
for N in 1000 10000 100000 1000000; do
  for C in base sin-indices; do scripts/performance/run.sh exp4-volume 3 --size $N --condition $C; done
done
node scripts/performance/kit/report.mjs scripts/performance/results/exp4-volume/base
node scripts/performance/kit/report.mjs scripts/performance/results/exp4-volume/sin-indices \
  --compare scripts/performance/results/exp4-volume/base
```

Lo que se sale del procedimiento común:

- `report.mjs` junta las repeticiones de una carpeta, que son de un solo tamaño: hay que mover o vaciar `results/exp4-volume/<condición>/` entre tamaños, o guardar cada una con su tamaño.
- `explain.mjs --phase despues` escribe en `docs/specs/incidents/014-indices-de-consultas/resultados/`, donde ya están los de 10.000, 100.000 y 1.000.000 de la 014, y los sobrescribe. `sin-indices` crea ficheros nuevos.
- Las plantillas de 100.000 y 1.000.000 tienen que ser de la misma `scriptVersion` que la etiqueta: la que traiga otra versión (por ejemplo, 3, de la rama de #353) no vale, y hay que regenerarla.

## 4. Resultados

Tablas de `report.mjs`, una por tamaño y condición, con p50, p95, p99, peticiones por segundo, errores y SLO de cada repetición:

| Incidencias | Con índices (`base`) | Sin índices (`sin-indices`) |
|---:|---|---|
| 1.000 | [exp4-1000-base](resultados/exp4-1000-base.md) | [exp4-1000-sin-indices](resultados/exp4-1000-sin-indices.md) |
| 10.000 | [exp4-10000-base](resultados/exp4-10000-base.md) | [exp4-10000-sin-indices](resultados/exp4-10000-sin-indices.md) |
| 100.000 | [exp4-100000-base](resultados/exp4-100000-base.md) | [exp4-100000-sin-indices](resultados/exp4-100000-sin-indices.md) |
| 1.000.000 | [exp4-1000000-base](resultados/exp4-1000000-base.md) | [exp4-1000000-sin-indices](resultados/exp4-1000000-sin-indices.md) |

No hubo errores HTTP ni fallos funcionales en ninguna operación.

### Con y sin índices

Cada valor es la mediana de las tres repeticiones, tal como sale en las tablas. La bajada es:

> bajada (%) = (sin índices − con índices) / sin índices × 100

Por ejemplo, el p50 de `inbox_default` con 1.000.000: (416,1 − 8,5) / 416,1 × 100 = 98,0 %. Un valor negativo significa que con índices tardó más.

| Operación | Incidencias | p50 sin → con (ms) | Bajada p50 | p95 sin → con (ms) | Bajada p95 |
|---|---:|---:|---:|---:|---:|
| `inbox_default` | 1.000 | 6,2 → 6,3 | −1,6 % | 10,9 → 11,0 | −0,9 % |
| `inbox_default` | 10.000 | 8,1 → 6,1 | 24,7 % | 14,3 → 11,6 | 18,9 % |
| `inbox_default` | 100.000 | 31,8 → 7,0 | 78,0 % | 39,5 → 12,5 | 68,4 % |
| `inbox_default` | 1.000.000 | 416,1 → 8,5 | 98,0 % | 502,1 → 14,2 | 97,2 % |
| `inbox_filtered` | 1.000 | 5,6 → 5,7 | −1,8 % | 7,7 → 7,5 | 2,6 % |
| `inbox_filtered` | 10.000 | 7,4 → 7,6 | −2,7 % | 10,0 → 13,7 | −37,0 % |
| `inbox_filtered` | 100.000 | 32,8 → 6,4 | 80,5 % | 40,3 → 8,1 | 79,9 % |
| `inbox_filtered` | 1.000.000 | 404,8 → 8,9 | 97,8 % | 475,1 → 11,0 | 97,7 % |
| `inbox_cursor` | 1.000 | 5,0 → 5,0 | 0,0 % | 6,4 → 6,6 | −3,1 % |
| `inbox_cursor` | 10.000 | 7,1 → 5,7 | 19,7 % | 9,0 → 7,3 | 18,9 % |
| `inbox_cursor` | 100.000 | 36,5 → 5,5 | 84,9 % | 47,1 → 7,7 | 83,7 % |
| `inbox_cursor` | 1.000.000 | 485,2 → 7,2 | 98,5 % | 581,1 → 10,2 | 98,2 % |
| `map_center` | 1.000 | 6,5 → 6,5 | 0,0 % | 8,9 → 9,3 | −4,5 % |
| `map_center` | 10.000 | 12,4 → 12,6 | −1,6 % | 16,4 → 15,7 | 4,3 % |
| `map_center` | 100.000 | 48,6 → 16,7 | 65,6 % | 59,0 → 22,5 | 61,9 % |
| `map_center` | 1.000.000 | 509,9 → 74,7 | 85,4 % | 602,7 → 108,4 | 82,0 % |
| `map_city` | 1.000 | 9,8 → 10,0 | −2,0 % | 12,2 → 12,8 | −4,9 % |
| `map_city` | 10.000 | 17,4 → 9,2 | 47,1 % | 21,9 → 11,4 | 47,9 % |
| `map_city` | 100.000 | 111,2 → 13,5 | 87,9 % | 137,9 → 20,0 | 85,5 % |
| `map_city` | 1.000.000 | 893,3 → 70,1 | 92,2 % | 1.731,5 → 106,5 | 93,8 % |
| `create_incident` | 1.000 | 6,5 → 6,3 | 3,1 % | 9,6 → 9,2 | 4,2 % |
| `create_incident` | 10.000 | 6,1 → 6,0 | 1,6 % | 9,1 → 9,3 | −2,2 % |
| `create_incident` | 100.000 | 6,0 → 5,9 | 1,7 % | 8,6 → 9,1 | −5,8 % |
| `create_incident` | 1.000.000 | 6,2 → 6,2 | 0,0 % | 9,2 → 9,9 | −7,6 % |

- **Con 1.000** no hay diferencia: los rangos de las repeticiones se solapan en las seis operaciones (sección 5).
- **Con 10.000** mejoran `inbox_default`, `inbox_cursor` y `map_city`. `map_center` no cambia. El p95 de `inbox_filtered` es peor con índices (10,0 → 13,7 ms, sin solape), con el p50 igual; los datos no dicen por qué.
- **Con 100.000 y 1.000.000** las cinco lecturas bajan más de un 60 % en p50 y p95.
- **El alta** no cambia en ningún tamaño.

### Mis incidencias, adjuntos y comentarios (C4 y C5)

Solo se miden con índices. No dependen del tamaño de la base, como se esperaba. Entre los cuatro tamaños, las medianas van:

| Operaciones | p50 (ms) | p95 (ms) |
|---|---:|---:|
| C4: `mine_filtered_desc`, `mine_filtered_asc` y `mine_deep` | 2,1–3,1 | 2,9–4,3 |
| C5: `attachments_*` y `comments_*` | 2,4–2,9 | 3,2–3,9 |

### Bandeja por departamento (`inbox_department`)

Solo los datos; el análisis está en las [conclusiones](#bandeja-por-departamento).

| Operación | Incidencias | p50 sin → con (ms) | Bajada p50 | p95 sin → con (ms) | Bajada p95 |
|---|---:|---:|---:|---:|---:|
| `inbox_department` | 1.000 | 8,6 → 9,7 | −12,8 % | 11,2 → 13,9 | −24,1 % |
| `inbox_department` | 10.000 | 24,2 → 14,9 | 38,4 % | 30,2 → 20,0 | 33,8 % |
| `inbox_department` | 100.000 | 256,5 → 36,2 | 85,9 % | 299,0 → 56,5 | 81,1 % |
| `inbox_department` | 1.000.000 | 3.115,1 → 694,7 | 77,7 % | 4.824,7 → 798,6 | 83,4 % |

Mínimo y máximo de las tres repeticiones:

| Operación | Incidencias | p50 sin | p50 con | p95 sin | p95 con | ¿Se solapan? |
|---|---:|---:|---:|---:|---:|---|
| `inbox_department` | 1.000 | 8,6–9,5 | 9,6–11,0 | 11,1–13,3 | 11,8–15,4 | solo p95 |
| `inbox_department` | 10.000 | 23,8–24,8 | 14,9–15,0 | 28,2–41,5 | 18,7–22,8 | no |
| `inbox_department` | 100.000 | 255,6–269,7 | 36,0–37,4 | 298,3–344,2 | 48,2–57,1 | no |
| `inbox_department` | 1.000.000 | 3.090,5–3.284,6 | 694,1–711,9 | 4.755,1–5.052,0 | 785,0–815,8 | no |

- **SLO de lectura (200/500/1.000 ms).** Con índices, lo cumple hasta 100.000 y no con 1.000.000, en ninguna de las tres repeticiones: p50 de 694,7 ms, p95 de 798,6 ms y p99 de 872,0 ms. Sin índices, no lo cumple con 100.000 (por el p50) ni con 1.000.000.
- **Ritmo.** Con 1.000.000 y sin índices baja a 3,08 pet./s (sección 5).

### Planes de consulta

Los de C1 a C5 están en la sección 2. Para el mapa con todos los estados, que es el que mide k6, la única evidencia es anterior: las [pruebas de candidatos de la spec 014](../specs/incidents/014-indices-de-consultas/resultados/pruebas-candidatos-1000000.md), del 2026-12-05.

| Consulta | Tamaño | Antes de la migración | Con la migración |
|---|---|---|---|
| C2 mapa del centro, todos los estados | 1.000.000 | Parallel Seq Scan + Sort, 194,8 ms | Index Scan `incidents_priority_rank_created_idx`, 8,9 ms |

Es una sola ejecución con la caché caliente, no una mediana, y con otra versión de los datos. Vale solo para el mapa del centro con 1.000.000: no hay un plan equivalente con 100.000 ni para el mapa de toda la ciudad.

## 5. Variabilidad y `dropped_iterations`

Mínimo y máximo de las tres repeticiones, en ms. La última columna dice si los rangos de las dos condiciones se solapan; si se solapan, la diferencia no es concluyente.

| Operación | Incidencias | p50 sin | p50 con | p95 sin | p95 con | ¿Se solapan? |
|---|---:|---:|---:|---:|---:|---|
| `inbox_default` | 1.000 | 5,7–6,3 | 6,3–6,9 | 10,8–11,2 | 10,6–12,1 | sí |
| `inbox_default` | 10.000 | 7,9–8,1 | 5,9–6,1 | 14,0–14,3 | 10,8–12,2 | no |
| `inbox_default` | 100.000 | 31,3–31,9 | 6,4–7,0 | 37,7–40,2 | 12,2–12,5 | no |
| `inbox_default` | 1.000.000 | 409,9–424,9 | 7,8–8,6 | 483,3–522,6 | 14,1–14,9 | no |
| `inbox_filtered` | 1.000 | 5,6–5,7 | 5,5–6,7 | 7,3–7,9 | 7,2–8,6 | sí |
| `inbox_filtered` | 10.000 | 7,4–7,5 | 7,3–7,8 | 9,3–12,5 | 13,4–13,9 | solo p50 |
| `inbox_filtered` | 100.000 | 32,5–33,1 | 6,3–6,5 | 38,9–47,6 | 8,1–8,5 | no |
| `inbox_filtered` | 1.000.000 | 404,1–416,0 | 8,5–9,0 | 467,3–504,6 | 10,7–12,9 | no |
| `inbox_cursor` | 1.000 | 4,8–5,1 | 4,9–5,6 | 6,3–6,4 | 6,4–7,2 | sí |
| `inbox_cursor` | 10.000 | 6,9–7,1 | 5,4–5,9 | 8,8–9,8 | 7,0–7,9 | no |
| `inbox_cursor` | 100.000 | 34,7–37,4 | 5,3–5,6 | 46,0–49,7 | 6,9–8,0 | no |
| `inbox_cursor` | 1.000.000 | 483,9–500,8 | 7,1–7,6 | 561,5–594,6 | 8,7–10,6 | no |
| `map_center` | 1.000 | 6,1–6,6 | 6,1–6,7 | 8,8–9,1 | 8,7–9,8 | sí |
| `map_center` | 10.000 | 12,3–12,7 | 12,4–12,7 | 15,5–18,0 | 15,6–20,9 | sí |
| `map_center` | 100.000 | 46,2–48,8 | 16,0–17,4 | 57,9–62,0 | 20,7–24,3 | no |
| `map_center` | 1.000.000 | 313,0–511,6 | 74,3–74,9 | 594,7–681,1 | 107,7–110,5 | no |
| `map_city` | 1.000 | 9,7–10,0 | 9,9–10,1 | 12,2–12,5 | 12,3–13,0 | sí |
| `map_city` | 10.000 | 17,4–18,8 | 9,1–9,3 | 21,8–22,2 | 11,4–11,9 | no |
| `map_city` | 100.000 | 110,6–112,8 | 13,0–13,6 | 135,4–148,4 | 16,5–23,1 | no |
| `map_city` | 1.000.000 | 884,6–918,7 | 68,7–71,8 | 1.714,5–1.733,1 | 99,0–108,7 | no |
| `create_incident` | 1.000 | 6,1–6,5 | 6,1–6,4 | 9,6–9,7 | 8,8–9,7 | sí |
| `create_incident` | 10.000 | 6,0–6,2 | 6,0–6,5 | 8,7–9,3 | 9,0–10,0 | sí |
| `create_incident` | 100.000 | 6,0–6,1 | 5,8–6,0 | 8,1–9,6 | 8,7–9,3 | sí |
| `create_incident` | 1.000.000 | 6,1–6,3 | 6,0–6,3 | 9,0–9,8 | 9,2–11,2 | sí |

- **`map_center` sin índices con 1.000.000** es la operación más irregular: en una repetición el p50 fue de 313,0 ms y en las otras dos, de 509,9 y 511,6 ms. Aun así, la más rápida queda lejos de los 74,9 ms de la más lenta con índices.
- **`dropped_iterations`:** no hay. El modelo es cerrado (`constant-vus`): cada usuario virtual espera su respuesta antes de pedir otra vez, así que k6 no descarta iteraciones.
- **Cómo se ve entonces la saturación:** en que baja el ritmo. Son 10 usuarios con una petición por segundo cada uno, es decir, 10 pet./s mientras las respuestas tarden menos de 1 s. Si tardan más, el usuario no llega a la siguiente petición a tiempo. Pasa en dos operaciones, las dos sin índices y con 1.000.000 (peticiones de la fase de medida / 120 s):

  | Operación | Peticiones por repetición | Ritmo (mediana) | Ritmo esperado |
  |---|---|---:|---:|
  | `inbox_department` | 354, 370 y 373 | 370 / 120 = 3,08 pet./s | 10 pet./s |
  | `map_city` | 951, 969 y 955 | 955 / 120 = 7,96 pet./s | 10 pet./s |

  En todas las demás el ritmo es de 10,00 pet./s.
- **Repeticiones descartadas:** ninguna de las 24. Los ensayos previos del 18 y el 29 de diciembre, con 1.000 incidencias, no cuentan como resultado.

## 6. Observabilidad

**Sin datos de recorridos por tabla.** `postgres_exporter` se conecta a la base `urbanpulse` (`DB_NAME` en `docker-compose.yml`), y el experimento se mide en `urbanpulse_bench`. Las estadísticas por tabla de PostgreSQL solo se ven desde la propia base, así que los paneles "Recorridos secuenciales por tabla" y "Recorridos por índice por tabla" no recogen este experimento. Es un límite: que las consultas usan los índices se apoya en los `EXPLAIN`, no en Grafana.

**Qué muestran las capturas.** La operación `map_city` con 1.000.000 de incidencias, en la repetición 3 de cada condición (la del p95 mediano) y solo en la fase de medida:

| Condición | Repetición | Rango (UTC) |
|---|---|---|
| `base` | `20261231T093221Z-r3` | 2026-12-31, 09:50:38 a 09:52:36 |
| `sin-indices` | `20261231T110538Z-r3` | 2026-12-31, 11:23:51 a 11:25:51 |

Para leerlas:

- Los ejes de tiempo están en hora local (UTC+1).
- **Las escalas cambian entre las dos condiciones y no todos los ejes verticales empiezan en cero:** hay que comparar las cifras, no la altura de las líneas.
- Las cifras del texto están leídas de la gráfica, así que son aproximadas. Las exactas son las de la sección 4.

### p95: cliente (k6) frente a servidor

Tablero *Monolito*.

| Con índices (`base`) | Sin índices (`sin-indices`) |
|---|---|
| ![p95 de k6 y del servidor en map_city, con índices](capturas/exp4-1000000-base-p95.png) | ![p95 de k6 y del servidor en map_city, sin índices](capturas/exp4-1000000-sin-indices-p95.png) |

Con índices, el p95 de `map_city` se mantiene entre unos 100 y 112 ms, tanto en k6 como en el servidor (`/api/v1/search/map-incidents`). Sin índices, es de unos 1,72 s en k6 y de 1,75 a 1,77 s en el servidor. Cliente y servidor casi coinciden: el tiempo se va en atender la petición, no entre k6 y la aplicación. El del servidor se estima con un histograma, y por eso puede salir algo por encima del de k6.

La medida son solo esas dos líneas, `map_city` y `/search/map-incidents`. Las de `inbox_department` y `map_center` son restos de las operaciones anteriores, y las de `setup` y `/auth/login`, de la preparación (el inicio de sesión), que no se mide.

### Peticiones por segundo: cliente (k6) frente a servidor

Tablero *Monolito*.

| Con índices (`base`) | Sin índices (`sin-indices`) |
|---|---|
| ![Peticiones por segundo de k6 y del servidor en map_city, con índices](capturas/exp4-1000000-base-peticiones.png) | ![Peticiones por segundo de k6 y del servidor en map_city, sin índices](capturas/exp4-1000000-sin-indices-peticiones.png) |

Con índices, el ritmo llega a las 10 pet./s previstas y ahí se queda. Sin índices, se estabiliza en torno a 7,9 pet./s, en k6 y en el servidor: es la saturación de la sección 5 (7,96 pet./s).

La subida inicial no es del sistema. Cada punto se calcula con una ventana de tiempo hacia atrás, y la de los primeros incluye el reposo y el calentamiento.

### CPU del proceso y pausas del GC

Tablero *Monolito*.

| Con índices (`base`) | Sin índices (`sin-indices`) |
|---|---|
| ![CPU de la aplicación y tiempo en GC en map_city, con índices](capturas/exp4-1000000-base-cpu.png) | ![CPU de la aplicación y tiempo en GC en map_city, sin índices](capturas/exp4-1000000-sin-indices-cpu.png) |

La CPU de la aplicación es baja en las dos condiciones: entre el 3,6 y el 4,8 % con índices, y entre el 3,1 y el 3,8 % sin ellos. El tiempo en GC no pasa del 0,9 % con índices ni del 1,5 % sin ellos. La aplicación no va justa de CPU cuando baja el ritmo.

Es solo la CPU del proceso de la aplicación. La de PostgreSQL no se midió, así que estos datos no dicen si es la que limita.

### Aciertos de la caché de PostgreSQL

Tablero *Base de datos del monolito*. Suma todas las bases del servidor, incluida `urbanpulse_bench`.

| Con índices (`base`) | Sin índices (`sin-indices`) |
|---|---|
| ![Aciertos de la caché de PostgreSQL en map_city, con índices](capturas/exp4-1000000-base-cache.png) | ![Aciertos de la caché de PostgreSQL en map_city, sin índices](capturas/exp4-1000000-sin-indices-cache.png) |

Con índices, el primer punto marca un 70 % y desde el segundo es del 100 %: PostgreSQL encuentra en su caché casi todos los bloques que lee. Sin índices se queda entre el 47,5 y el 48,4 %: más de la mitad de los bloques no están en ella. Encaja con recorrer la tabla entera, pero no lo demuestra, porque faltan los recorridos por tabla. Tampoco dice cuánto se lee del disco: un bloque que no está en la caché de PostgreSQL puede estar en la del sistema operativo.

## 7. Conclusiones

### Qué aportan los índices

- **El conjunto de los tres índices hace que la bandeja y el mapa aguanten 1.000.000 de incidencias.** Con ellos, `inbox_default`, `inbox_filtered`, `inbox_cursor`, `map_center` y `map_city` cumplen su SLO en los cuatro tamaños y en todas las repeticiones. Sin ellos, ninguna lo cumple con 1.000.000.
- **Hasta 100.000 no hacen falta para cumplir el SLO** en esas cinco operaciones: sin índices también lo cumplen, aunque tardan más. El punto en que dejan de cumplirlo está entre 100.000 y 1.000.000, y no se ha medido.
- **La bandeja casi no crece con el volumen; el mapa, sí.** Con índices, de 1.000 a 1.000.000, el p50 de `inbox_default` pasa de 6,3 a 8,5 ms. El de `map_center` pasa de 6,5 a 74,7 ms y el de `map_city`, de 10,0 a 70,1 ms, casi todo entre 100.000 y 1.000.000. Sigue dentro del SLO. La causa no es verificable con estos datos: faltaría el `EXPLAIN` del mapa con todos los estados sobre estas bases.

### Regla de la spec 014, índice por índice

`sin-indices` borra los tres índices a la vez. Por eso k6 demuestra el efecto del conjunto, no el de cada uno; la justificación de cada índice sale de los `EXPLAIN`. La regla pide que, con 100.000 incidencias o más, el plan deje de recorrer la tabla o el tiempo mediano baje al menos un 50 %, y que el coste en las escrituras quede anotado.

| Índice | Evidencia (`EXPLAIN`) | Sin → con | Bajada | ¿Cumple? |
|---|---|---|---:|---|
| `incidents_open_priority_rank_created_idx` | C1, primera página: de Seq Scan + Sort a Index Scan | 100.000: 35 → 0,26 ms<br>1.000.000: 234 → 1,9 ms | 99,3 %<br>99,2 % | Sí |
| `incidents_priority_rank_created_idx` | C2, mapa del centro con todos los estados: de Parallel Seq Scan + Sort a Index Scan | 1.000.000: 194,8 → 8,9 ms | 95,4 % | Sí, con 1.000.000, por las pruebas del 2026-12-05. Con 100.000 no hay plan |
| `incidents_open_location_idx` | C3, duplicados: de Seq Scan a Bitmap Heap Scan | 100.000: 24 → 0,22 ms<br>1.000.000: 131 → 0,83 ms | 99,1 %<br>99,4 % | Sí. k6 no mide C3, que se calcula después de responder al alta |

### Coste en las escrituras

- **En la petición no se nota.** El p50 de `create_incident` con 1.000.000 es de 6,2 ms con y sin índices. El p95 sube de 9,2 a 9,9 ms, dentro de la variación entre repeticiones, y cumple el SLO en todos los tamaños.
- **En PostgreSQL sí hay coste, pequeño por alta.** Insertar 10.000 incidencias pasó de 454 a 1.074 ms con 1.000.000 ([decisión de la 014](../specs/incidents/014-indices-de-consultas/resultados/decision.md)): (1.074 − 454) / 10.000 = 0,06 ms más por alta, demasiado poco para verlo en k6. Esa medida incluye también la columna `priority_rank`, que `sin-indices` no quita.
- **Espacio:** 38,7 + 10,5 + 8,1 = 57,3 MB con 1.000.000 (misma fuente).

### Bandeja por departamento

#### Lo medido

- **Cumple el SLO de lectura hasta 100.000 incidencias y no con 1.000.000.** Dónde deja de cumplirlo, entre esos dos tamaños, no se ha medido. Con índices:

  | Incidencias | p50 (SLO 200 ms) | p95 (SLO 500 ms) | p99 (SLO 1.000 ms) |
  |---:|---:|---:|---:|
  | 100.000 | 36,2 | 56,5 | 62,4 |
  | 1.000.000 | **694,7** | **798,6** | 872,0 |

- **Lo lento es filtrar por departamento, no la bandeja.** Con 1.000.000, el p50 de `inbox_default` es de 8,5 ms.
- **Los índices de la 014 ayudan, pero no bastan:** con 1.000.000, el p50 baja de 3.115,1 a 694,7 ms.

#### Lo que apunta el código, sin demostrar

- **Causa probable: cada petición carga en memoria todas las incidencias asignadas al departamento.** `AssignmentService.incidentIdsAssignedTo` devuelve todos sus ids, también los de las cerradas, y `StaffIncidentInboxService` los usa para filtrar como mucho 100 incidencias (cinco lotes de 20). El coste crece con el departamento, no con la página.
- **No parece que falte un índice.** Esa consulta ya tiene el suyo, `assignments_department_active_idx`, y estaba en las dos condiciones.
- **La página que midió k6 sale vacía.** k6 entra como operador y no envía estados, así que en la versión medida pide solo `REPORTED` y `VALIDATED`, y una incidencia asignada ya no vuelve a ninguno de los dos. La petición lee los lotes sin encontrar nada. Con otros estados podría leer menos lotes, pero cargaría la misma lista.

#### Nota (2027-01-01): causa demostrada y arreglada

- **Cargar la lista era lo lento.** La bandeja ya filtra por lotes (spec [`search/019`](../specs/search/019-departamento-por-lotes/spec.md)) y cumple el SLO con 1.000.000 de incidencias. En una misma máquina, distinta de la de este experimento, el p50 baja de 1.704,9 a 24,3 ms y el p95, de 2.371,8 a 74,0 ([medición](../specs/search/019-departamento-por-lotes/medicion.md)).
- **No faltaba un índice.** El `EXPLAIN` da 88 ms para los 400.231 ids del departamento, leídos por índice. El resto del tiempo es llevarlos a la aplicación, montarlos y esperar turno de CPU.
- **La página ya no sale vacía.** Desde la #445, si el operador filtra por departamento sin marcar estados, se buscan todos. Las cifras de este experimento son de antes.
- **La deuda [D-L8](../specs/lifecycle/deuda-tecnica.md) queda abierta solo para el panel**, que sigue cargando la lista entera.

### Límites

- **Una sola máquina, un portátil,** con k6, la aplicación y PostgreSQL juntos. Los tiempos absolutos no valen para otro entorno.
- **Poca concurrencia:** 10 usuarios y una operación cada vez. No dice qué pasa con carga mezclada ni cuántos usuarios aguanta (experimento 2). Además, al saturarse, un modelo cerrado envía menos peticiones, así que en las dos operaciones que saturan el tiempo sería peor con un ritmo de llegada fijo.
- **Orden fijo:** de menor a mayor tamaño, y siempre `base` antes que `sin-indices`. Un efecto del orden no se puede descartar, aunque la base se restauró en cada repetición.
- **Consultas que k6 no cubre:** los duplicados (C3) y el mapa del centro con varios filtros, el caso que empeora con los índices (D-26).
- **Sin recorridos por tabla** en Grafana (sección 6).
- **Aplicación de `v0.2.0`:** los cambios posteriores no están medidos.
