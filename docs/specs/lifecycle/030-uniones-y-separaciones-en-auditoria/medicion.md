# Medición · 030 · Uniones y separaciones en la auditoría

Spec: [spec.md](spec.md) · Plan: [plan.md](plan.md) (paso 4) · Guion: [medicion.sql](medicion.sql)

**El índice nuevo entra.** Sin él, buscar la historia y guardar un cambio de estado recorren toda la tabla.

| Operación | Sin el índice (mediana) | Con él (mediana) |
|---|---|---|
| Historia, por los dos UUID | 36,2 ms | 0,08 ms |
| Guardar un cambio de estado | 47,6 ms | 0,30 ms |

Ocupa 360 kB, porque solo tiene las filas con otra incidencia.

**Lo demás apenas cambia:**

| Operación | Antes: mediana (p95) | Después: mediana (p95) |
|---|---|---|
| Historia de una incidencia | 0,06 ms (0,09) | 0,08 ms (0,14) |
| Guardar un cambio de estado | 0,21 ms (0,41) | 0,30 ms (0,41) |
| Mediana y p90, un año | 167 ms (191) | 170 ms (223) |
| Calcular todos los periodos, al reconstruir | 3,5 s | 2,6 s |

La última es una sola ejecución: no se aprecia coste, pero tampoco demuestra una mejora.

**La migración tarda 6,2 s.** Casi todo es añadir la columna, que reescribe la tabla.

## Cómo se midió

- **Datos:** los de la [spec 024](../024-consultas-de-auditoria/medicion.md), con 5.000 uniones y 1.000 separaciones más. En total, 557.000 eventos y 306.000 periodos.
- **Dónde:** PostgreSQL 16 en Docker, en un contenedor propio con 2 núcleos y una sola conexión. Una pasada.
- **Repeticiones:** 1.000 por operación, cada una con otra incidencia; 20 en la mediana y el p90, y en lo que va sin el índice.
- **Qué no incluye:** solo se mide la base de datos, no el servicio ni la red.

Para repetirla, desde la raíz del repositorio y en Bash (en Git Bash, antes, `export MSYS_NO_PATHCONV=1`):

```bash
docker run -d --rm --name audit-medicion-030 --cpus 2 -e POSTGRES_PASSWORD=bench -e POSTGRES_DB=audit_030 postgres:16
until docker exec audit-medicion-030 pg_isready -h 127.0.0.1 -U postgres -d audit_030; do sleep 1; done
docker cp services/audit/src/main/resources/db/migration audit-medicion-030:/migraciones
docker cp docs/specs/lifecycle/024-consultas-de-auditoria audit-medicion-030:/medicion-024
docker cp docs/specs/lifecycle/030-uniones-y-separaciones-en-auditoria/medicion.sql audit-medicion-030:/medicion.sql
psql="docker exec audit-medicion-030 psql -q -U postgres -d audit_030"
# La de los índices por incidencia no va: los crea el guion de la 024
$psql -f /migraciones/V202612180900__audit_events.sql -f /migraciones/V202612261200__audit_events_reject_truncate.sql \
      -f /migraciones/V202612261900__audit_summaries.sql -f /migraciones/V202612262130__audit_query_indexes.sql
$psql -f /medicion-024/medicion.sql > /dev/null
$psql -f /medicion.sql
docker stop audit-medicion-030
```
