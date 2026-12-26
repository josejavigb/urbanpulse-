# Medición · 024 · Consultas de auditoría

Spec: [spec.md](spec.md) · Plan: [plan.md](plan.md) (pasos 3 y 4) · Guiones: [medicion.sql](medicion.sql) y [medicion-consultas.sql](medicion-consultas.sql)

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

## Reconstrucción

Con los mismos 550.000 eventos, rehacer las tres tablas tarda **entre 3,3 y 4,2 s** en tres ejecuciones. Casi todo, unos 3 s, son los periodos. Es lo que esperan los eventos que lleguen mientras tanto.

## Cómo se midió

- **Datos:** 100.000 incidencias en un año, con 550.000 eventos y 300.000 periodos.
- **Dónde:** PostgreSQL 16 en Docker, con su configuración por defecto, 16 núcleos y 8 GB. Una sola conexión.
- **Base:** una nueva, creada solo para esto, con las migraciones del servicio menos la de estos índices.

Para repetirla, desde la raíz del repositorio y en Bash:

```bash
docker run -d --name audit-medicion -e POSTGRES_PASSWORD=bench -e POSTGRES_DB=audit_indices postgres:16
# Cuando esté lista: las migraciones de services/audit, en orden y sin la de índices, y después el guion
for f in V202612180900__audit_events V202612261200__audit_events_reject_truncate V202612261900__audit_summaries; do
  docker exec -i audit-medicion psql -U postgres -d audit_indices < services/audit/src/main/resources/db/migration/$f.sql
done
docker cp docs/specs/lifecycle/024-consultas-de-auditoria audit-medicion:/medicion
docker exec audit-medicion psql -U postgres -d audit_indices -f /medicion/medicion.sql
```
