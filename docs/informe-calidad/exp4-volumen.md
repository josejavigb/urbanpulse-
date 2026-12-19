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
  - `base`: la aplicación tal cual, con los índices de la 014.
  - `sin-indices`: la misma, con los tres índices de `V202612051820__incidents_add_query_indexes.sql` borrados después de restaurar la base y antes de arrancar el backend. La columna `priority_rank` se queda. El índice de `reporter_created` no se toca.
  - En las dos se siembran los adjuntos y comentarios de C5 (`seedC5`), porque las plantillas los traen vacíos.
- **Operaciones** (k6, etiqueta `operation`):
  - C1, bandeja del personal: `inbox_default`; `inbox_filtered` (categoría, prioridad y 30 días); `inbox_cursor` (segunda página); `inbox_department` (con `departmentId`, el departamento con más asignaciones activas: el peor caso de D-L8, **de José, #229**).
  - C2, mapa con límite de 500: `map_center` (caja del centro) y `map_city` (toda la ciudad).
  - C4, mis incidencias: `mine_filtered_desc` y `mine_filtered_asc` (con estado y categoría) y `mine_deep` (una página profunda).
  - C5, adjuntos y comentarios de la incidencia sembrada: `attachments_first`, `attachments_cursor`, `comments_first`, `comments_cursor`.
  - `create_incident`, como en el experimento 1: lo que cuestan los índices en las escrituras.
  - C3 (duplicados) solo con `EXPLAIN`: lo calcula un *listener* asíncrono y no hay una petición que medir.
- **Dos fuentes, dos preguntas:** k6 da el tiempo de punta a punta (p50, p95 y p99) y `explain.mjs` el plan de C1 a C5 (`EXPLAIN (ANALYZE, BUFFERS)`, mediana de tres ejecuciones tras una de calentamiento), con plan a medida y genérico en C1 y C2.
- **C5 con siembra fija:** la siembra es la misma de `explain.mjs` (2.000 adjuntos y 2.000 comentarios en la incidencia de C5, y 20 en cada una de las 5.000 primeras). Como no depende del tamaño, se espera un resultado plano entre tamaños y entre condiciones. Es una comprobación de que el índice de C5, que ya existía, sigue funcionando, no un resultado a explicar.
- **Fases:** calentamiento de 30 s y medida de 2 min por operación (catorce operaciones por repetición). Con 1.000 incidencias, una repetición dura unos 47 minutos: cada operación, unos 3 min 15 s (2 min 36 s de k6 y el resto de reposo, arranque del contenedor de k6 y preparación), más 1 min para restaurar la base, prepararla y arrancar el backend. Con 1.000.000, la restauración de la plantilla añade algunos minutos.
- **Repeticiones:** tres por tamaño y condición: 24 repeticiones, unas 19 horas de medida.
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
