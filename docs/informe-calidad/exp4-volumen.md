# Experimento 4 · Volumen de datos

**Responsables:** José (carga por SQL y mediciones) y Fernando (índices) · **Issues:** #195 y #229 · **Estado:** sin ejecutar

Carga de datos: spec [`incidents/010`](../specs/incidents/010-carga-de-datos-por-sql/spec.md) · Plantilla: [plantilla común](plantilla-experimento.md)

## 1. Pregunta

¿Cómo cambian las operaciones al pasar de 1.000 a 1.000.000 de incidencias, y qué aportan los índices de la 014? (El profesor lo quiere sobre todo de volumen, validación del 1 de diciembre.)

Lo decide el SLO de cada operación del DD-007 (7.2), el de su grupo: lectura 200/500/1.000 ms (p50/p95/p99), mapa y escritura 300/800/1.500 ms. Además, la regla de decisión de la spec [`incidents/014`](../specs/incidents/014-indices-de-consultas/spec.md) (criterio 4): un índice se justifica si, con 100.000 incidencias o más, el plan pasa de recorrer la tabla a usar el índice o el tiempo mediano baja al menos un 50 %, y el coste en las escrituras queda anotado. Aquí se mide si lo sigue cumpliendo de punta a punta, con k6, y no solo en PostgreSQL.

## 2. Diseño

- **Máquina:** el experimento se mide entero en una sola máquina, la de Fernando (#369; pendiente de que José lo confirme en #195). AMD Ryzen 7 5825U, 8 núcleos y 16 hilos, 31,4 GB de RAM, Windows 11 Pro 10.0.26300, Docker Desktop 28.5.2 con Docker Compose 2.40.3. Docker ve 16 CPU y unos 15,3 GiB de memoria (el límite de WSL2), sin límites por contenedor. k6 es `grafana/k6:1.2.2`, en contenedor y en la misma máquina que la aplicación. Es un portátil: se mide enchufado, en modo de máximo rendimiento y con lo demás cerrado. Las conclusiones valen para esta máquina.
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

Pendiente: una tabla de `report.mjs` por tamaño y condición de índices, en `resultados/`, y los planes de consulta.

## 5. Variabilidad y `dropped_iterations`

Pendiente.

## 6. Observabilidad

Pendiente. Tablero *Base de datos del monolito*: "Recorridos secuenciales por tabla", "Recorridos por índice por tabla" y "Aciertos de la caché de PostgreSQL".

## 7. Conclusiones

Pendiente.
