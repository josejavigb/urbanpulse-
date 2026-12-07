# Pruebas de candidatos en 1.000.000 de incidencias

Cada variante parte de una copia limpia de `urbanpulse_ref_1000000` (semilla 42). Cada consulta se ejecuta dos veces y se muestra la segunda (caché caliente): plan con las filas reales y tiempo de ejecución. SQL literal con los estados reales de la aplicación (bandeja del OPERATOR, del TECHNICIAN y del ADMIN, mapa con todos los estados y con las abiertas) y, al final de cada variante, dos sentencias preparadas con `plan_cache_mode = force_generic_plan`. Generado con `EXPLAIN (ANALYZE, BUFFERS)` el 2026-12-05.

## Antes (sin índices nuevos; orden por el CASE de prioridad)

```
== C1 operador (REPORTED, VALIDATED)
 Limit (filas=21)
         ->  Sort (filas=18)
               ->  Parallel Seq Scan on incidents (filas=33333)
 Execution Time: 302.312 ms
== C1 tecnico (ASSIGNED)
 Limit (filas=21)
         ->  Sort (filas=16)
               ->  Parallel Seq Scan on incidents (filas=23333)
 Execution Time: 174.473 ms
== C1 operador con cursor (rango 1, hace 90 dias)
 Limit (filas=21)
         ->  Sort (filas=16)
               ->  Parallel Seq Scan on incidents (filas=31798)
 Execution Time: 253.692 ms
== C1 admin (todos los estados)
 Limit (filas=21)
         ->  Sort (filas=16)
               ->  Parallel Seq Scan on incidents (filas=333333)
 Execution Time: 411.956 ms
== C2 mapa por defecto (todos los estados), centro
 Limit (filas=501)
         ->  Sort (filas=395)
               ->  Parallel Seq Scan on incidents (filas=43014)
 Execution Time: 194.825 ms
== C2 mapa abiertas, centro
 Limit (filas=501)
         ->  Sort (filas=388)
               ->  Parallel Seq Scan on incidents (filas=11576)
 Execution Time: 203.349 ms
== C3 duplicados
   ->  Parallel Seq Scan on incidents (filas=18)
 Execution Time: 180.395 ms
== Escrituras (10000 filas, se deshace)
== C2 generico, todos los estados, ciudad
 Limit (filas=501)
         ->  Sort (filas=391)
               ->  Parallel Seq Scan on incidents (filas=333333)
 Execution Time: 673.331 ms
== C1 generico, operador
 Limit (filas=21)
         ->  Sort (filas=17)
               ->  Parallel Seq Scan on incidents (filas=33333)
 Execution Time: 306.366 ms
```

## A: priority_rank + (priority_rank, created_at, id) + (created_at), completos

```
== C1 operador (REPORTED, VALIDATED)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 156.887 ms
== C1 tecnico (ASSIGNED)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 118.881 ms
== C1 operador con cursor (rango 1, hace 90 dias)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 1065.015 ms
== C1 admin (todos los estados)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 0.146 ms
== C2 mapa por defecto (todos los estados), centro
 Limit (filas=501)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 5.627 ms
== C2 mapa abiertas, centro
 Limit (filas=501)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 147.585 ms
== C3 duplicados
   ->  Parallel Bitmap Heap Scan on incidents (filas=18)
         ->  Bitmap Index Scan on incidents_created_idx (filas=82035)
 Execution Time: 249.100 ms
== Escrituras (10000 filas, se deshace)
== C2 generico, todos los estados, ciudad
 Limit (filas=501)
         ->  Parallel Index Scan using incidents_priority_rank_created_idx on incidents (filas=363)
 Execution Time: 26.571 ms
== C1 generico, operador
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 192.840 ms
```

## B: los mismos, parciales con status in (abiertos)

```
== C1 operador (REPORTED, VALIDATED)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 4.300 ms
== C1 tecnico (ASSIGNED)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 2.045 ms
== C1 operador con cursor (rango 1, hace 90 dias)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 134.952 ms
== C1 admin (todos los estados)
 Limit (filas=21)
         ->  Sort (filas=18)
               ->  Parallel Seq Scan on incidents (filas=333333)
 Execution Time: 470.368 ms
== C2 mapa por defecto (todos los estados), centro
 Limit (filas=501)
         ->  Sort (filas=404)
               ->  Parallel Seq Scan on incidents (filas=43014)
 Execution Time: 202.607 ms
== C2 mapa abiertas, centro
 Limit (filas=501)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 4.968 ms
== C3 duplicados
   ->  Parallel Seq Scan on incidents (filas=18)
 Execution Time: 157.629 ms
== Escrituras (10000 filas, se deshace)
== C2 generico, todos los estados, ciudad
 Limit (filas=501)
         ->  Sort (filas=399)
               ->  Parallel Seq Scan on incidents (filas=333333)
 Execution Time: 604.906 ms
== C1 generico, operador
 Limit (filas=21)
         ->  Sort (filas=16)
               ->  Parallel Seq Scan on incidents (filas=33333)
 Execution Time: 238.747 ms
```

## A + (latitude, longitude) completo

```
== C1 operador (REPORTED, VALIDATED)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 148.851 ms
== C1 tecnico (ASSIGNED)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 115.054 ms
== C1 operador con cursor (rango 1, hace 90 dias)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 1014.528 ms
== C1 admin (todos los estados)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 0.113 ms
== C2 mapa por defecto (todos los estados), centro
 Limit (filas=501)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 7.998 ms
== C2 mapa abiertas, centro
 Limit (filas=501)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 203.196 ms
== C3 duplicados
 Bitmap Heap Scan on incidents (filas=55)
         ->  Bitmap Index Scan on incidents_lat_lon_idx (filas=710)
         ->  Bitmap Index Scan on incidents_created_idx (filas=82035)
 Execution Time: 59.953 ms
== Escrituras (10000 filas, se deshace)
== C2 generico, todos los estados, ciudad
 Limit (filas=501)
   ->  Sort (filas=501)
         ->  Index Scan using incidents_lat_lon_idx on incidents (filas=1000000)
 Execution Time: 6399.824 ms
== C1 generico, operador
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 160.275 ms
```

## Final: migración V202612051820

```
== C1 operador (REPORTED, VALIDATED)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 4.564 ms
== C1 tecnico (ASSIGNED)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 1.259 ms
== C1 operador con cursor (rango 1, hace 90 dias)
 Limit (filas=21)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 165.195 ms
== C1 admin (todos los estados)
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 0.106 ms
== C2 mapa por defecto (todos los estados), centro
 Limit (filas=501)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 8.897 ms
== C2 mapa abiertas, centro
 Limit (filas=501)
   ->  Index Scan using incidents_open_priority_rank_created_idx on incidents (filas=501)
 Execution Time: 6.276 ms
== C3 duplicados
 Bitmap Heap Scan on incidents (filas=55)
   ->  Bitmap Index Scan on incidents_open_location_idx (filas=176)
 Execution Time: 2.028 ms
== Escrituras (10000 filas, se deshace)
== C2 generico, todos los estados, ciudad
 Limit (filas=501)
         ->  Parallel Index Scan using incidents_priority_rank_created_idx on incidents (filas=371)
 Execution Time: 23.875 ms
== C1 generico, operador
 Limit (filas=21)
   ->  Index Scan using incidents_priority_rank_created_idx on incidents (filas=21)
 Execution Time: 170.187 ms
```

