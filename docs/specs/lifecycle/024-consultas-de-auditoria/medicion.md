# Medición · 024 · Consultas de auditoría

Spec: [spec.md](spec.md) · Plan: [plan.md](plan.md) (pasos 3, 4 y 9) · Guiones: [medicion.sql](medicion.sql), [medicion-consultas.sql](medicion-consultas.sql), [medicion-lecturas.sql](medicion-lecturas.sql) y [medicion-carga.sh](medicion-carga.sh)

## Índices por incidencia

**Los dos entran.** Cada cambio de estado lee los eventos de su incidencia y borra sus periodos. Sin índices, las dos operaciones recorren la tabla entera, y tardan más cuanto más crece el registro.

| Operación | Sin índice | Con índice | Índice |
|---|---|---|---|
| Leer los eventos de una incidencia | 29,7 ms · 11.127 bloques | 0,05 ms · 10 bloques | `audit_events (incident_uuid, occurred_at, event_id)` |
| Borrar sus periodos | 13,6 ms · 3.415 bloques | 0,03 ms · 13 bloques | `incident_state_periods (incident_uuid)` |

Es la tercera ejecución de cada una, con `EXPLAIN (ANALYZE, BUFFERS)`. Sin índice, el plan es un `Seq Scan`; con él, un `Bitmap Index Scan`.

**Lo que cuestan:**

| Tabla | Insertar 20.000 filas, sin índice | Con índice | Tamaño del índice |
|---|---|---|---|
| `audit_events` | 114 ms | 164 ms | 43 MB, con 101 MB de tabla |
| `incident_state_periods` | 127 ms | 105 ms: no se aprecia coste | 10 MB, con 37 MB de tabla |

Es la mediana de tres. En `audit_events` son unas 2,5 µs más por evento, frente a los 43 ms que ahorra cada cambio de estado.

## Índices de las consultas

**Entran los dos de `audit_events`, y ninguno de `incident_state_periods`.**

| Índice | ¿Entra? | Por qué |
|---|---|---|
| `audit_events (occurred_at, event_id)` | Sí | El listado deja de recorrer la tabla entera |
| `audit_events (actor_id, occurred_at, event_id)` | Sí | El otro no ayuda con quien tiene pocas acciones, como un ciudadano |
| `incident_state_periods (status, left_at)` | No | No mejora un mes y empeora un año |
| `incident_state_periods (left_at)` | No | Ahorra 11 ms en un mes y nada en un año, a cambio de encarecer cada escritura |

**Tiempo de cada consulta**, en ms:

| Consulta | Sin índices | Con `(occurred_at, event_id)` | Con los dos |
|---|---|---|---|
| Listado sin filtros | 125 | 0,01 | 0,02 |
| Listado de un mes | 45 | 0,02 | 0,02 |
| Listado, página intermedia | 53 | 0,02 | 0,03 |
| Listado de una persona del personal | 62 | 0,14 | 0,03 |
| Listado de un ciudadano | 29 | 28 | 0,01 |
| Listado por tipo de acción | 30 | 0,02 | 0,02 |
| Actividad por persona, un año | 809 | 3,5 | 3,3 |

| Consulta | Sin índice | Con `(status, left_at)` | Con `(left_at)` |
|---|---|---|---|
| Mediana y p90, un mes | 29 | 29 | 18 |
| Mediana y p90, un año | 183 | 240 | 188 |

La primera tabla compara el servicio sin ninguno de estos índices, con el primero y con los dos. La segunda ya lleva los dos de `audit_events`, salvo su primera columna, que solo lleva el primero; esas consultas no leen `audit_events`. La mediana y el p90 necesitan todos los periodos del intervalo: con un año, casi toda la tabla.

**Lo que cuestan**, al insertar 20.000 filas (mediana de cinco):

| Tabla | Sin ellos | Con ellos |
|---|---|---|
| `audit_events` | 160 ms | 267 ms con los dos, unas 5 µs más por evento |
| `incident_state_periods`, con `(left_at)` | 136 ms | 167 ms |

## Calcular sobre el registro o leer las tablas resumen

**Las tablas resumen son unas cuatro veces más rápidas**, también con varias consultas a la vez. p95 de los cuatro indicadores mezclados, con un año de periodo:

| Consultas a la vez | Sobre el registro | Con tablas resumen |
|---|---|---|
| 1 | 696 ms | 175 ms |
| 4 | 1.987 ms | 506 ms |
| 10 | 8.529 ms | 2.306 ms |

El objetivo es un p95 de 500 ms. Con una consulta se cumple; con cuatro se queda en el límite, y con diez no se cumple. **Lo caro es solo la mediana y el p90.** El p95 de cada indicador, con tablas resumen:

| Consultas a la vez | Actividad | Reabiertas y rechazadas | Por persona | Mediana y p90 |
|---|---|---|---|---|
| 1 | 4 ms | 1 ms | 4 ms | 188 ms |
| 4 | 57 ms | 4 ms | 54 ms | 617 ms |
| 10 | 103 ms | 9 ms | 101 ms | 2.600 ms |

- **Es el caso más desfavorable:** un año entero, sin pausa entre consultas y con 2 núcleos. Un mes de mediana y p90 tarda 29 ms, no 183.
- **Lo que falta lo cubre la caché** ([#388](https://github.com/josejavigb/urbanpulse-/issues/388)).
- **No sustituye a la medición del RQ-5**, que se hace con k6 y a través del servicio. Aquí solo se mide la base de datos.

## Reconstrucción

Con los mismos 550.000 eventos, rehacer las tres tablas tarda **entre 3,3 y 4,2 s** en tres ejecuciones. Casi todo, unos 3 s, son los periodos. Es lo que esperan los eventos que lleguen mientras tanto.

## Cómo se midió

- **Datos:** 100.000 incidencias en un año, con 550.000 eventos y 300.000 periodos.
- **Dónde:** PostgreSQL 16 en Docker, con su configuración por defecto y 8 GB.
  - Índices por incidencia y reconstrucción: 16 núcleos y una sola conexión.
  - Índices de las consultas y comparación: 2 núcleos.
- **Comparación:** `pgbench` lanza los indicadores al azar durante 25 s en cada caso. Son entre 78 y 123 consultas sobre el registro, y entre 496 y 887 sobre las tablas. Los índices son los que tiene el servicio.
- **Base:** una nueva, creada solo para esto, con las migraciones del servicio menos las de los índices.

Para repetirla, desde la raíz del repositorio y en Bash:

```bash
docker run -d --name audit-medicion -e POSTGRES_PASSWORD=bench -e POSTGRES_DB=audit_indices postgres:16
# Cuando esté lista: las migraciones de services/audit, en orden y sin las de índices, y después el guion
for f in V202612180900__audit_events V202612261200__audit_events_reject_truncate V202612261900__audit_summaries; do
  docker exec -i audit-medicion psql -U postgres -d audit_indices < services/audit/src/main/resources/db/migration/$f.sql
done
docker cp docs/specs/lifecycle/024-consultas-de-auditoria audit-medicion:/medicion
docker exec audit-medicion psql -U postgres -d audit_indices -f /medicion/medicion.sql

# Los índices de las consultas y, ya con los que entran, la comparación (25 s por caso, seis casos)
docker update --cpus 2 audit-medicion
docker exec audit-medicion psql -q -U postgres -d audit_indices -f /medicion/medicion-lecturas.sql
docker exec -i audit-medicion psql -U postgres -d audit_indices < services/audit/src/main/resources/db/migration/V202612262130__audit_query_indexes.sql
docker exec audit-medicion bash /medicion/medicion-carga.sh 25
```
