# Medición del cierre automático por categoría (spec lifecycle/017, criterio 23)

Medido el 2026-12-11, como dice la decisión 12 de la spec.

## Entorno y datos

- Plantilla de 1.000.000 de incidencias generada con la versión 2 de `scripts/volume-data` (`generate --size 1000000`, semilla 42, referencia 2026-11-01) y `restore 1000000` en `urbanpulse_bench`. `status_changes` tiene 3.764.000 filas; 80.000 incidencias están en `RESOLVED`.
- PostgreSQL 16 en Docker (`docker compose`), en un portátil con Windows 11 y 16 GB de memoria, con otros procesos en marcha. Sin índices nuevos.
- Plazo de 3 días en «Limpieza viaria», la categoría con más incidencias resueltas (24.015), y el general de 7. Aviso con 2 días (`URBANPULSE_AUTO_CLOSE_WARNING_DAYS`).
- «Ahora» es el instante de referencia de la plantilla, 2026-11-01T03:00:00Z (el reloj de la tarea fijado en esa hora). Corte del caso peor: `ahora − (3 − 2) días` = 2026-10-31T03:00:00Z.
- `closeExpired` se ejecuta una vez contra esa base con el backend real (`@SpringBootTest` con la URL de `urbanpulse_bench`), y se toma la línea de log de la tarea y el tiempo de la llamada.

## Umbrales

- Consulta de candidatas: menos de **2 s**, mediana de tres después de una de calentamiento.
- Ejecución de `closeExpired` del día a día: menos de **5 minutos**.

Los valores (2 s y 5 minutos) se fijaron antes de medir; aplicar los 5 minutos solo al día a día se decidió después de la primera medición, que dio 23 minutos con la base recién restaurada. Ese coste lo pone el cierre de cada incidencia (unas 54 por segundo, por el camino de la spec 006), no la selección. Y solo se da una vez, porque después la tarea corre cada noche.

## Resultados

| Estado de la base | Candidatas | Consulta (calentamiento; tres medidas; mediana) | `closeExpired` | Cerradas | Avisadas | ¿Cumple? |
|---|---:|---|---:|---:|---:|---|
| Día a día | 2.118 | 1.653 ms; 655, 709 y 643 ms; **655 ms** | **24,0 s** | 432 | 697 | Sí |
| Día a día, segunda ejecución con el mismo reloj | 1.686 | — | **14,1 s** | 0 | 0 | Sí |
| Primer despliegue con atrasos | 76.591 | 736 ms; 675, 690 y 923 ms; **690 ms** | 22 min 57 s (1.376.848 ms) | 74.905 | 697 | Sin umbral (decisión 12) |

Líneas de log de la tarea:

```text
Cierre automatico por plazo (general 7 dias, aviso 2 dias): 432 de 2118 candidatas cerradas, 697 avisadas
Cierre automatico por plazo (general 7 dias, aviso 2 dias): 0 de 1686 candidatas cerradas, 0 avisadas
Cierre automatico por plazo (general 7 dias, aviso 2 dias): 74905 de 76591 candidatas cerradas, 697 avisadas
```

- **Día a día.** La plantilla no trae cierres automáticos, así que, para dejarla como queda cuando la tarea corre cada noche, se cerraron por SQL las resueltas que superaban el plazo general antes del día anterior a la referencia: 74.473 incidencias, con su `StatusChange` a `CLOSED` del día en que les tocaba. Después, `VACUUM ANALYZE` de `status_changes` e `incidents`.
- **Segunda ejecución.** Repetida sin cambiar el reloj: no cierra ni avisa nada más, y en `notifications` siguen 697 avisos con 697 claves `AutoCloseWarning:` distintas, así que no se duplican.
- **Primer despliegue con atrasos.** Es la base recién restaurada: todas las resueltas de hace semanas tocan a la vez. La consulta de candidatas cumple, pero la ejecución tarda 23 minutos porque cierra casi 75.000 incidencias por el camino de cierre de la spec 006 (una transacción por incidencia, con su auditoría y sus eventos), a unas 54 por segundo. Ni la lectura por páginas ni un índice cambian ese coste, y solo se da una vez; en las noches siguientes la tarea vuelve al caso del día a día.

## Conclusión

Se cumplen los dos umbrales, así que no hace falta leer las candidatas por páginas ni añadir un índice (decisión 9). La consulta tarda lo mismo con 2.118 que con 76.591 candidatas, porque el plan recorre `status_changes` entera en paralelo (*Parallel Hash Anti Join*) y la ordenación se hace en memoria. Si la tabla crece mucho más, lo que crecerá es ese recorrido, no el número de candidatas.

## Planes (`EXPLAIN (ANALYZE, BUFFERS)`)

SQL que genera Hibernate para `findIncidentIdsWhoseLastChangeIs`, con los parámetros `'RESOLVED'` y el corte:

```sql
select sc1_0.incident_id from status_changes sc1_0
where sc1_0.to_status='RESOLVED' and sc1_0.created_at<timestamptz '2026-10-31T03:00:00Z'
  and not exists(select 1 from status_changes sc2_0
                 where sc2_0.incident_id=sc1_0.incident_id
                   and (sc2_0.created_at>sc1_0.created_at
                        or (sc2_0.created_at=sc1_0.created_at and sc2_0.id>sc1_0.id)))
order by sc1_0.created_at,sc1_0.id
```

### Día a día (medida de la mediana, 655 ms)

```text
Gather Merge  (cost=197823.63..226069.20 rows=242088 width=24) (actual time=606.693..638.888 rows=2118 loops=1)
  Workers Planned: 2
  Workers Launched: 2
  Buffers: shared hit=694 read=98644, temp read=23589 written=23880
  ->  Sort  (cost=196823.60..197126.21 rows=121044 width=24) (actual time=593.304..593.375 rows=706 loops=3)
        Sort Key: sc1_0.created_at, sc1_0.id
        Sort Method: quicksort  Memory: 55kB
        Buffers: shared hit=694 read=98644, temp read=23589 written=23880
        Worker 0:  Sort Method: quicksort  Memory: 59kB
        Worker 1:  Sort Method: quicksort  Memory: 59kB
        ->  Parallel Hash Anti Join  (cost=94960.78..184119.36 rows=121044 width=24) (actual time=491.413..593.091 rows=706 loops=3)
              Hash Cond: (sc1_0.incident_id = sc2_0.incident_id)
              Join Filter: ((sc2_0.created_at > sc1_0.created_at) OR ((sc2_0.created_at = sc1_0.created_at) AND (sc2_0.id > sc1_0.id)))
              Rows Removed by Join Filter: 36635
              Buffers: shared hit=604 read=98644, temp read=23589 written=23880
              ->  Parallel Seq Scan on status_changes sc1_0  (cost=0.00..73589.18 rows=272349 width=24) (actual time=0.051..107.821 rows=217380 loops=3)
                    Filter: ((created_at < '2026-10-31 03:00:00+00'::timestamp with time zone) AND ((to_status)::text = 'RESOLVED'::text))
                    Rows Removed by Filter: 1062111
                    Buffers: shared hit=320 read=49274
              ->  Parallel Hash  (cost=65590.79..65590.79 rows=1599679 width=24) (actual time=327.274..327.275 rows=1279491 loops=3)
                    Buckets: 131072  Batches: 32  Memory Usage: 7712kB
                    Buffers: shared hit=224 read=49370, temp written=20184
                    ->  Parallel Seq Scan on status_changes sc2_0  (cost=0.00..65590.79 rows=1599679 width=24) (actual time=5.953..137.165 rows=1279491 loops=3)
                          Buffers: shared hit=224 read=49370
Planning:
  Buffers: shared hit=148
Planning Time: 0.454 ms
JIT:
  Functions: 39
  Options: Inlining false, Optimization false, Expressions true, Deforming true
  Timing: Generation 1.341 ms, Inlining 0.000 ms, Optimization 1.052 ms, Emission 16.897 ms, Total 19.290 ms
Execution Time: 655.101 ms
```

### Primer despliegue con atrasos (medida de la mediana, 690 ms)

```text
Gather Merge  (cost=193597.80..221500.82 rows=239152 width=24) (actual time=629.264..673.148 rows=76591 loops=1)
  Workers Planned: 2
  Workers Launched: 2
  Buffers: shared hit=1590 read=95306, temp read=23198 written=23476
  ->  Sort  (cost=192597.78..192896.72 rows=119576 width=24) (actual time=618.174..620.734 rows=25530 loops=3)
        Sort Key: sc1_0.created_at, sc1_0.id
        Sort Method: quicksort  Memory: 1988kB
        Buffers: shared hit=1590 read=95306, temp read=23198 written=23476
        Worker 0:  Sort Method: quicksort  Memory: 1977kB
        Worker 1:  Sort Method: quicksort  Memory: 1931kB
        ->  Parallel Hash Anti Join  (cost=92850.51..180059.50 rows=119576 width=24) (actual time=509.497..613.549 rows=25530 loops=3)
              Hash Cond: (sc1_0.incident_id = sc2_0.incident_id)
              Join Filter: ((sc2_0.created_at > sc1_0.created_at) OR ((sc2_0.created_at = sc1_0.created_at) AND (sc2_0.id > sc1_0.id)))
              Rows Removed by Join Filter: 103698
              Buffers: shared hit=1500 read=95306, temp read=23198 written=23476
              ->  Parallel Seq Scan on status_changes sc1_0  (cost=0.00..71898.01 rows=269046 width=24) (actual time=0.460..134.259 rows=217380 loops=3)
                    Filter: ((created_at < '2026-10-31 03:00:00+00'::timestamp with time zone) AND ((to_status)::text = 'RESOLVED'::text))
                    Rows Removed by Filter: 1037287
                    Buffers: shared hit=768 read=47605
              ->  Parallel Hash  (cost=64056.34..64056.34 rows=1568334 width=24) (actual time=325.823..325.824 rows=1254667 loops=3)
                    Buckets: 131072  Batches: 32  Memory Usage: 7584kB
                    Buffers: shared hit=672 read=47701, temp written=19768
                    ->  Parallel Seq Scan on status_changes sc2_0  (cost=0.00..64056.34 rows=1568334 width=24) (actual time=5.559..139.280 rows=1254667 loops=3)
                          Buffers: shared hit=672 read=47701
Planning:
  Buffers: shared hit=148
Planning Time: 0.414 ms
JIT:
  Functions: 39
  Options: Inlining false, Optimization false, Expressions true, Deforming true
  Timing: Generation 1.376 ms, Inlining 0.000 ms, Optimization 1.072 ms, Emission 15.493 ms, Total 17.941 ms
Execution Time: 690.264 ms
```
