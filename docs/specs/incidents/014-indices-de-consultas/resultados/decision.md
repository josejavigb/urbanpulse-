# Decisión de índices (pasos 4 y 6 del plan)

Datos: línea base (`<tamaño>-antes.md`) y medición con la migración (`<tamaño>-despues.md`) en 10.000, 100.000 y 1.000.000 de incidencias (1.000 no se midió: en 10.000 todas las consultas tardan menos de 12 ms y la curva ya se ve desde ahí), más dos rondas de prueba de candidatos sobre copias de las plantillas de 100.000 y 1.000.000. Todas las tablas son la mediana de tres ejecuciones tras una de calentamiento.

## Línea base

Entre 10.000 y 100.000 incidencias, C1, C2 y C3 crecen unas diez veces: el coste es lineal con el tamaño de la tabla, porque todas hacen `Seq Scan` (C1 y C2, además, un `Sort` aparte). C4 y C5 ya tenían índice y tardan menos de 0,5 ms en todos los tamaños.

## Candidatos y por qué se descartaron

Los planes y tiempos de cada variante en 1.000.000, cada una sobre una copia limpia de la plantilla, están en `pruebas-candidatos-1000000.md`.

| Candidato | Resultado |
|---|---|
| `(priority_rank, created_at, id)` completo, solo | Perfecto cuando se piden todos los estados (bandeja del ADMIN, mapa sin filtro), pero con los estados del OPERATOR o del TECHNICIAN recorre muchas cerradas leyendo la tabla fila a fila: C1 con cursor pasó de 266 a 989 ms en 1.000.000 |
| `(created_at)` | C3 lo usa, pero la ventana de 30 días tiene 82.000 filas en 1.000.000: no mejora (172 → 225 ms) |
| `(latitude, longitude)` completo | El plan genérico del mapa lo usa con toda la ciudad: 503 → 6.218 ms en 1.000.000 |
| Parciales con `status in (...abiertos)` | PostgreSQL no puede deducir ese predicado del `status not in (...)` de C3 |
| `(status, created_at, id)` para C1 (candidato de la spec) | No se probó: no sirve el `ORDER BY` por prioridad (la spec ya lo advertía), así que seguiría habiendo `Sort`. Lo sustituye la decisión 2 |
| `(reporter_id, status, created_at desc, id desc)` para C4 (candidato de la spec) | No se probó: C4 ya usa `incidents_reporter_created_idx` y tarda menos de 0,4 ms en 1.000.000, con y sin filtro de estado. No hay nada que mejorar |
| C1 y C2 con `Specification` (decisión 3) | No mejora el plan genérico de C2: la caja y el límite también son parámetros. No entra |

## Migración elegida

`V202612051820__incidents_add_query_indexes.sql`:

- columna generada `priority_rank` (decisión 2), que usan el `ORDER BY` de C1 y C2 y el filtro del cursor de C1;
- `incidents_priority_rank_created_idx (priority_rank, created_at, id)`, para cuando se piden todos los estados;
- `incidents_open_priority_rank_created_idx`, el mismo orden con `where status not in ('RESOLVED', 'CLOSED', 'REJECTED')`, para la bandeja del personal y el mapa de las abiertas;
- `incidents_open_location_idx (latitude, longitude)` con el mismo predicado, para C3. Parcial, para que el plan genérico del mapa no pueda usarlo.

El predicado de los parciales es el mismo texto que el de C3. PostgreSQL deduce de él también los `status in (...)` de la bandeja y del mapa cuando los estados son abiertos.

## Resultado en 1.000.000 de incidencias (plan a medida)

| Consulta | Antes | Después |
|---|---:|---:|
| C1 bandeja, primera página | 253 ms | 1,4 ms |
| C1 con categoría, prioridad y 30 días | 153 ms | 4,7 ms |
| C1 con cursor | 266 ms | 155 ms (pasa de `Seq Scan` a `Index Scan`) |
| C2 mapa, caja del centro | 216 ms | 6,3 ms |
| C2 mapa, toda la ciudad | 301 ms | 1,4 ms |
| C2 mapa, centro con filtros | 157 ms | **236 ms** |
| C3 duplicados | 172 ms | 1,0 ms |

Con todos los estados, que es la bandeja del ADMIN y el mapa sin filtro (lo que piden por defecto `StaffIncidentInboxService` y `IncidentMapService`), C1 pasa de 412 a 0,1 ms y C2 en el centro de 195 a 8,9 ms. El plan genérico del mapa con toda la ciudad pasa de 673 a 24 ms. Estos casos no están en el catálogo del script, que mide C2 con los cinco estados abiertos: están en `pruebas-candidatos-1000000.md`, con su plan.

Todos los índices cumplen el criterio 4 en 100.000 y en 1.000.000. Las mismas filas y el mismo orden los comprueba `IncidentQueryIndexesIntegrationTest`.

## Costes y riesgos aceptados

- **Escrituras:** insertar 10.000 incidencias pasa de 454 a 1.074 ms en 1.000.000 (de 0,05 a 0,11 ms por alta). Aplicar la migración tarda 12 s.
- **Tamaño en 1.000.000:** `incidents_priority_rank_created_idx` 38,7 MB, `incidents_open_priority_rank_created_idx` 10,5 MB e `incidents_open_location_idx` 8,1 MB (en 100.000: 5,1, 1,3 y 1,0 MB).
- **Mapa del centro con filtros:** empeora de 157 a 236 ms. PostgreSQL usa `incidents_open_location_idx` (34.700 abiertas en la caja) y lee 21.500 bloques salteados, casi todos de disco con `shared_buffers` de 128 MB. Queda como D-26.
- **Planes genéricos:** con `plan_cache_mode = force_generic_plan`, C1 con filtros o con cursor empeora (hasta 574 ms) y C2 sigue en `Seq Scan`. Con el modo por defecto (`auto`), PostgreSQL solo pasa al plan genérico si su coste estimado no supera el de los planes a medida, y aquí lo supera, así que la aplicación sigue con los planes a medida. Queda como D-27.
- **k6:** sin carga concurrente todavía (D-25).
