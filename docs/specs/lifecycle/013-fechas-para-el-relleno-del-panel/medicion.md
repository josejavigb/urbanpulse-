# Medición · 013 · Fechas para el relleno del panel

Spec: [spec.md](spec.md) (decisión 7, criterio 10) · Plan: [plan.md](plan.md) (paso 5, decisión 5) · Guion: [medicion.sql](medicion.sql)

Mide `StatusChangeRepository.findResolutionDatesAfter`, la consulta de `StatusChangeService.resolutionDates`, con 100.000 y 1.000.000 de incidencias: la consulta de la primera versión (**antes**, join antes de agrupar, plan decisión 2) y la elegida (**después**, agrupar primero y buscar el departamento con una subconsulta escalar, plan decisión 5). Sin índices nuevos.

## La consulta medida

El SQL que genera Hibernate 7.2 para la consulta elegida, copiado del log de `StatusChangeRepositoryIntegrationTest` con `logging.level.org.hibernate.SQL=debug` (plan, decisión 4):

```sql
select
    sc1_0.incident_id,
    min(case
        when sc1_0.to_status='RESOLVED'
            then sc1_0.created_at
    end),
    min(case
        when sc1_0.to_status='CLOSED'
            then sc1_0.created_at
    end),
    (select
        a1_0.department_id
    from
        assignments a1_0
    where
        a1_0.incident_id=sc1_0.incident_id
        and a1_0.ended_at is null)
from
    status_changes sc1_0
where
    sc1_0.incident_id>?
group by
    sc1_0.incident_id
order by
    sc1_0.incident_id
fetch
    first ? rows only
```

`medicion.sql` la ejecuta con los dos parámetros cambiados por variables de `psql` (`:after` y `:lim` = 1.001). La de antes, también del log de Hibernate, era:

```sql
select sc1_0.incident_id, min(case when sc1_0.to_status='RESOLVED' then sc1_0.created_at end),
       min(case when sc1_0.to_status='CLOSED' then sc1_0.created_at end), a1_0.department_id
from status_changes sc1_0
left join assignments a1_0 on a1_0.incident_id=sc1_0.incident_id and a1_0.ended_at is null
where sc1_0.incident_id>?
group by sc1_0.incident_id, a1_0.department_id
order by sc1_0.incident_id
fetch first ? rows only
```

Para medirla se usó el mismo `medicion.sql` con esta consulta en su lugar.

## Resultado

Página de 1.000 (límite 1.001). Bloques = `Buffers: shared hit` del nodo superior, caché caliente (de las tres ejecuciones de cada página cuenta la última). Recorrido completo = todas las páginas de 1.000 con la misma consulta, en un bloque `DO`.

| Tamaño | Consulta | 1ª página | Página final | Final / 1ª | Recorrido completo |
|---|---|---|---|---|---|
| 100.000 | antes (orig) | 159 bl · 3,02 ms | 4.082 bl · 18,02 ms | ×25,7 | 791 ms |
| 100.000 | **después (a)** | 2.990 bl · 1,85 ms | 2.981 bl · 1,75 ms | ×1,0 | 49 ms |
| 1.000.000 | antes (orig) | 168 bl · 2,73 ms | 16.007 bl · 5,95 ms | ×95,3 | 56.834 ms |
| 1.000.000 | **después (a)** | 4.000 bl · 2,17 ms | 4.008 bl · 2,14 ms | ×1,0 | 553 ms |

- **Antes**, la página final leía 25 veces (100.000) y 95 veces (1.000.000) más bloques que la primera: el join con `assignments` se hacía antes de agrupar, por cada cambio de estado o recorriendo `assignments` desde el principio. Recorrer 1.000.000 tardaba casi un minuto.
- **Después**, cada página lee lo mismo en cualquier punto del recorrido (×1,0): `status_changes` por `status_changes_incident_created_idx` desde `after`, y una búsqueda en `assignments` por incidencia de la página. Recorrer 1.000.000 tarda medio segundo.
- Los tiempos varían con la carga de la máquina; los bloques, no. En una medición anterior de las mismas consultas (plan, decisión 5), el recorrido completo de 1.000.000 dio 62.088 ms antes y 524 ms después.

## Contra las condiciones del plan (paso 5)

| Condición | 100.000 | 1.000.000 |
|---|---|---|
| 1. `status_changes` por `status_changes_incident_created_idx` desde `after`, sin `Seq Scan` ni `Sort`/`HashAggregate` de la tabla | Sí: `Index Scan` con `Index Cond: (incident_id > after)` y `GroupAggregate` | Sí |
| 2. `assignments` por un índice que empieza por `incident_id`, con una búsqueda por incidencia de la página y sin `Seq Scan` (condición corregida, plan decisión 5) | Sí: `SubPlan` con `assignments_incident_started_idx`, `Index Cond: (incident_id = sc1_0.incident_id)` y `Filter: (ended_at IS NULL)`, 1.001 y 1.000 búsquedas | Sí |
| 3. La página final no lee muchos más bloques que la primera | Sí (×1,0) | Sí (×1,0) |

El criterio 10 se cumple sin añadir índices. PostgreSQL elige `assignments_incident_started_idx (incident_id, started_at desc, id desc)` con el filtro `ended_at is null` en vez del único parcial `assignments_incident_active_idx`: los dos empiezan por `incident_id` y cada búsqueda lee las asignaciones de una sola incidencia (en la carga, `Rows Removed by Filter: 0`).

## Máquina y bases

- Intel Core i7-12650H (16 hilos), 16 GB de RAM; Windows 11 con Docker Desktop (WSL2, 16 CPU y 7,6 GB para Docker).
- PostgreSQL 16.15 (`postgres:16`, contenedor del `docker-compose.yml` del proyecto), configuración por defecto. `medicion.sql` desactiva los trabajadores paralelos de `VACUUM` (`max_parallel_maintenance_workers = 0`): con 1.000.000, el `VACUUM` paralelo no cabe en el `/dev/shm` de 64 MB del contenedor.
- Bases de `scripts/volume-data/` (spec `incidents/010`), copiadas en `urbanpulse_bench` con `node scripts/volume-data/volume.mjs restore <N>` y comprobadas después con `verify`:

| Plantilla | Semilla | Fecha de referencia | Flyway | `status_changes` | `assignments` | Incidencias con cambios | Huella |
|---|---|---|---|---|---|---|---|
| `urbanpulse_ref_100000` | 42 | 2026-11-01 | `202611031200` | 376.400 | 80.600 | 95.000 | `261fb774…5a030fc` |
| `urbanpulse_ref_1000000` | 42 | 2026-11-01 | `202611031200` | 3.764.000 | 806.000 | 950.000 | `520a30ee…761a414` |

- Comando, para cada tamaño: `docker compose exec -T postgres psql -U urbanpulse -d urbanpulse_bench -v after=0 -f - < medicion.sql`. Fecha: 2026-12-06.

## Planes de ejecución

### 100.000

#### Después (a)

Primera página (`after = 0`):

```
                                                                                    QUERY PLAN
-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.42..8694.39 rows=1001 width=32) (actual time=0.010..1.813 rows=1001 loops=1)
   Buffers: shared hit=2990
   ->  GroupAggregate  (cost=0.42..711820.23 rows=81957 width=32) (actual time=0.010..1.764 rows=1001 loops=1)
         Group Key: sc1_0.incident_id
         Buffers: shared hit=2990
         ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.42..25232.99 rows=376400 width=25) (actual time=0.004..0.337 rows=3970 loops=1)
               Index Cond: (incident_id > 0)
               Buffers: shared hit=147
         SubPlan 1
           ->  Index Scan using assignments_incident_started_idx on assignments a1_0  (cost=0.29..8.31 rows=1 width=8) (actual time=0.001..0.001 rows=1 loops=1001)
                 Index Cond: (incident_id = sc1_0.incident_id)
                 Filter: (ended_at IS NULL)
                 Rows Removed by Filter: 0
                 Buffers: shared hit=2843
 Planning:
   Buffers: shared hit=4
 Planning Time: 0.065 ms
 Execution Time: 1.848 ms
(18 rows)
```

Página del final (`after = 98952`):

```
                                                                                   QUERY PLAN
--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.42..9654.27 rows=1001 width=32) (actual time=0.008..1.717 rows=1000 loops=1)
   Buffers: shared hit=2981
   ->  GroupAggregate  (cost=0.42..37497.07 rows=3888 width=32) (actual time=0.008..1.670 rows=1000 loops=1)
         Group Key: sc1_0.incident_id
         Buffers: shared hit=2981
         ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.42..5099.38 rows=3962 width=25) (actual time=0.003..0.326 rows=3958 loops=1)
               Index Cond: (incident_id > 98952)
               Buffers: shared hit=145
         SubPlan 1
           ->  Index Scan using assignments_incident_started_idx on assignments a1_0  (cost=0.29..8.31 rows=1 width=8) (actual time=0.001..0.001 rows=1 loops=1000)
                 Index Cond: (incident_id = sc1_0.incident_id)
                 Filter: (ended_at IS NULL)
                 Rows Removed by Filter: 0
                 Buffers: shared hit=2836
 Planning:
   Buffers: shared hit=4
 Planning Time: 0.067 ms
 Execution Time: 1.752 ms
(18 rows)
```

Recorrido completo: 95 páginas, 95.000 filas, 49 ms.

#### Antes (orig)

Primera página (`after = 0`):

```
                                                                                          QUERY PLAN
-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=1.32..145.81 rows=1001 width=32) (actual time=0.045..2.962 rows=1001 loops=1)
   Buffers: shared hit=159
   ->  GroupAggregate  (cost=1.32..54333.08 rows=376400 width=32) (actual time=0.045..2.909 rows=1001 loops=1)
         Group Key: sc1_0.incident_id, a1_0.department_id
         Buffers: shared hit=159
         ->  Incremental Sort  (cost=1.32..44923.08 rows=376400 width=33) (actual time=0.040..2.196 rows=3970 loops=1)
               Sort Key: sc1_0.incident_id, a1_0.department_id
               Presorted Key: sc1_0.incident_id
               Full-sort Groups: 118  Sort Method: quicksort  Average Memory: 27kB  Peak Memory: 27kB
               Buffers: shared hit=159
               ->  Merge Left Join  (cost=0.86..34452.12 rows=376400 width=33) (actual time=0.016..1.507 rows=3984 loops=1)
                     Merge Cond: (sc1_0.incident_id = a1_0.incident_id)
                     Buffers: shared hit=159
                     ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.42..25232.99 rows=376400 width=25) (actual time=0.006..0.425 rows=3984 loops=1)
                           Index Cond: (incident_id > 0)
                           Buffers: shared hit=147
                     ->  Materialize  (cost=0.29..3029.52 rows=80012 width=16) (actual time=0.007..0.261 rows=3776 loops=1)
                           Buffers: shared hit=12
                           ->  Index Scan using assignments_incident_active_idx on assignments a1_0  (cost=0.29..2829.49 rows=80012 width=16) (actual time=0.007..0.084 rows=845 loops=1)
                                 Buffers: shared hit=12
 Planning:
   Buffers: shared hit=18
 Planning Time: 0.265 ms
 Execution Time: 3.017 ms
(24 rows)
```

Página del final (`after = 98952`):

```
                                                                                         QUERY PLAN
--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=2.93..2126.50 rows=1001 width=32) (actual time=14.208..17.957 rows=1000 loops=1)
   Buffers: shared hit=4082
   ->  GroupAggregate  (cost=2.93..8492.98 rows=4002 width=32) (actual time=14.207..17.894 rows=1000 loops=1)
         Group Key: sc1_0.incident_id, a1_0.department_id
         Buffers: shared hit=4082
         ->  Incremental Sort  (cost=2.93..8392.93 rows=4002 width=33) (actual time=14.199..17.047 rows=3958 loops=1)
               Sort Key: sc1_0.incident_id, a1_0.department_id
               Presorted Key: sc1_0.incident_id
               Full-sort Groups: 118  Sort Method: quicksort  Average Memory: 27kB  Peak Memory: 27kB
               Buffers: shared hit=4082
               ->  Merge Left Join  (cost=0.83..8215.47 rows=4002 width=33) (actual time=14.161..16.216 rows=3958 loops=1)
                     Merge Cond: (sc1_0.incident_id = a1_0.incident_id)
                     Buffers: shared hit=4082
                     ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.42..5137.40 rows=4002 width=25) (actual time=0.006..0.533 rows=3958 loops=1)
                           Index Cond: (incident_id > 98952)
                           Buffers: shared hit=145
                     ->  Index Scan using assignments_incident_active_idx on assignments a1_0  (cost=0.29..2829.49 rows=80012 width=16) (actual time=0.006..9.715 rows=82912 loops=1)
                           Buffers: shared hit=3937
 Planning:
   Buffers: shared hit=18
 Planning Time: 0.308 ms
 Execution Time: 18.018 ms
(22 rows)
```

Recorrido completo: 95 páginas, 95.000 filas, 791 ms.

### 1.000.000

#### Después (a)

Primera página (`after = 0`):

```
                                                                                     QUERY PLAN
-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.43..9007.19 rows=1001 width=32) (actual time=0.014..2.123 rows=1001 loops=1)
   Buffers: shared hit=4000
   ->  GroupAggregate  (cost=0.43..4937954.96 rows=548798 width=32) (actual time=0.014..2.067 rows=1001 loops=1)
         Group Key: sc1_0.incident_id
         Buffers: shared hit=4000
         ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.43..252193.53 rows=3763706 width=25) (actual time=0.005..0.405 rows=3978 loops=1)
               Index Cond: (incident_id > 0)
               Buffers: shared hit=155
         SubPlan 1
           ->  Index Scan using assignments_incident_started_idx on assignments a1_0  (cost=0.42..8.44 rows=1 width=8) (actual time=0.001..0.001 rows=1 loops=1001)
                 Index Cond: (incident_id = sc1_0.incident_id)
                 Filter: (ended_at IS NULL)
                 Rows Removed by Filter: 0
                 Buffers: shared hit=3845
 Planning:
   Buffers: shared hit=4
 Planning Time: 0.134 ms
 Execution Time: 2.165 ms
(18 rows)
```

Página del final (`after = 998944`):

```
                                                                                   QUERY PLAN
--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.43..10206.22 rows=1001 width=32) (actual time=0.014..2.095 rows=1000 loops=1)
   Buffers: shared hit=4008
   ->  GroupAggregate  (cost=0.43..41465.90 rows=4067 width=32) (actual time=0.014..2.043 rows=1000 loops=1)
         Group Key: sc1_0.incident_id
         Buffers: shared hit=4008
         ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.43..7038.58 rows=4080 width=25) (actual time=0.005..0.419 rows=4011 loops=1)
               Index Cond: (incident_id > 998944)
               Buffers: shared hit=160
         SubPlan 1
           ->  Index Scan using assignments_incident_started_idx on assignments a1_0  (cost=0.42..8.44 rows=1 width=8) (actual time=0.001..0.001 rows=1 loops=1000)
                 Index Cond: (incident_id = sc1_0.incident_id)
                 Filter: (ended_at IS NULL)
                 Rows Removed by Filter: 0
                 Buffers: shared hit=3848
 Planning:
   Buffers: shared hit=4
 Planning Time: 0.101 ms
 Execution Time: 2.137 ms
(18 rows)
```

Recorrido completo: 950 páginas, 950.000 filas, 553 ms.

#### Antes (orig)

Primera página (`after = 0`):

```
                                                                                           QUERY PLAN
-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=1.55..161.37 rows=1001 width=32) (actual time=0.038..2.692 rows=1001 loops=1)
   Buffers: shared hit=168
   ->  GroupAggregate  (cost=1.55..546248.87 rows=3421326 width=32) (actual time=0.037..2.643 rows=1001 loops=1)
         Group Key: sc1_0.incident_id, a1_0.department_id
         Buffers: shared hit=168
         ->  Incremental Sort  (cost=1.55..455572.16 rows=3764230 width=33) (actual time=0.033..1.947 rows=3978 loops=1)
               Sort Key: sc1_0.incident_id, a1_0.department_id
               Presorted Key: sc1_0.incident_id
               Full-sort Groups: 119  Sort Method: quicksort  Average Memory: 27kB  Peak Memory: 27kB
               Buffers: shared hit=168
               ->  Merge Left Join  (cost=0.85..345869.36 rows=3764230 width=33) (actual time=0.013..1.331 rows=3990 loops=1)
                     Merge Cond: (sc1_0.incident_id = a1_0.incident_id)
                     Buffers: shared hit=168
                     ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.43..252202.71 rows=3764230 width=25) (actual time=0.005..0.377 rows=3990 loops=1)
                           Index Cond: (incident_id > 0)
                           Buffers: shared hit=155
                     ->  Materialize  (cost=0.42..30201.35 rows=800224 width=16) (actual time=0.006..0.238 rows=3785 loops=1)
                           Buffers: shared hit=13
                           ->  Index Scan using assignments_incident_active_idx on assignments a1_0  (cost=0.42..28200.79 rows=800224 width=16) (actual time=0.005..0.077 rows=846 loops=1)
                                 Buffers: shared hit=13
 Planning:
   Buffers: shared hit=20
 Planning Time: 0.163 ms
 Execution Time: 2.735 ms
(24 rows)
```

Página del final (`after = 998944`):

```
                                                                                         QUERY PLAN
--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=8.42..7620.52 rows=1001 width=32) (actual time=0.158..5.899 rows=1000 loops=1)
   Buffers: shared hit=16007
   ->  GroupAggregate  (cost=8.42..28563.28 rows=3755 width=32) (actual time=0.157..5.842 rows=1000 loops=1)
         Group Key: sc1_0.incident_id, a1_0.department_id
         Buffers: shared hit=16007
         ->  Incremental Sort  (cost=8.42..28469.40 rows=3755 width=33) (actual time=0.150..5.101 rows=4011 loops=1)
               Sort Key: sc1_0.incident_id, a1_0.department_id
               Presorted Key: sc1_0.incident_id
               Full-sort Groups: 119  Sort Method: quicksort  Average Memory: 27kB  Peak Memory: 27kB
               Buffers: shared hit=16007
               ->  Nested Loop Left Join  (cost=0.85..28300.78 rows=3755 width=33) (actual time=0.014..4.318 rows=4011 loops=1)
                     Buffers: shared hit=16007
                     ->  Index Scan using status_changes_incident_created_idx on status_changes sc1_0  (cost=0.43..6497.64 rows=3755 width=25) (actual time=0.006..0.452 rows=4011 loops=1)
                           Index Cond: (incident_id > 998944)
                           Buffers: shared hit=160
                     ->  Index Scan using assignments_incident_active_idx on assignments a1_0  (cost=0.42..5.80 rows=1 width=16) (actual time=0.001..0.001 rows=1 loops=4011)
                           Index Cond: (incident_id = sc1_0.incident_id)
                           Buffers: shared hit=15847
 Planning:
   Buffers: shared hit=20
 Planning Time: 0.189 ms
 Execution Time: 5.952 ms
(22 rows)
```

Recorrido completo: 950 páginas, 950.000 filas, 56.834 ms.
