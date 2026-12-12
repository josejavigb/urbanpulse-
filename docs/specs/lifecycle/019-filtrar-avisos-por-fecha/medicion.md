# Medición · 019 · Filtrar los avisos por fecha

Criterio 13 y decisión 6 de la [spec](spec.md). Medido el 2026-12-10.

## Entorno y datos

- PostgreSQL 16 de `docker compose`, en un portátil con Windows 11 y Docker Desktop.
- `scripts/volume-data` en la versión 2 (`scriptVersion` 2): `generate --size 100000` (semilla 42, referencia 2026-11-01, plantilla verificada) y `restore 100000` en `urbanpulse_bench`. La plantilla de 1.000.000 no se ha tocado.
- `notifications`: 373.800 filas. El destinatario con más avisos es el usuario 1, con 189, entre el 2025-11-05 y el 2026-10-14. Su día con más avisos es el 2025-11-22 de Madrid, con 4.
- Índice: `notifications_recipient_created_idx (recipient_id, created_at desc, id desc)`, de la spec 003. No se añade ninguno.

## Consultas

El SQL es el que genera Hibernate para `NotificationRepository.findByRecipientIdInRange` y `findByRecipientIdInRangeAfter`, capturado con `SPRING_JPA_SHOW_SQL=true` al ejecutar `NotificationRepositoryIntegrationTest`:

```sql
-- Primera página
select n1_0.id,n1_0.created_at,n1_0.email_status,n1_0.event_key,n1_0.incident_id,n1_0.message,n1_0.read,n1_0.recipient_id
from notifications n1_0
where n1_0.recipient_id=? and n1_0.created_at>=? and n1_0.created_at<?
order by n1_0.created_at desc,n1_0.id desc fetch first ? rows only

-- Con cursor
select ... from notifications n1_0
where n1_0.recipient_id=? and n1_0.created_at>=? and n1_0.created_at<?
  and (n1_0.created_at<? or (n1_0.created_at=? and n1_0.id<?))
order by n1_0.created_at desc,n1_0.id desc fetch first ? rows only
```

Se ejecutan como sentencias preparadas (`PREPARE` y `EXPLAIN (ANALYZE, BUFFERS) EXECUTE`), con `pageSize` 20, es decir, 21 filas. Hay una ejecución de calentamiento. Se mide con el plan concreto (`plan_cache_mode = auto`, el de las primeras ejecuciones) y con el plan genérico (`force_generic_plan`, el que puede acabar usando el driver tras cinco ejecuciones).

- **Un día:** el 2025-11-22 de Madrid, `[2025-11-21T23:00Z, 2025-11-22T23:00Z)`. El cursor es el 2.º aviso del día.
- **Un año:** `[2025-11-01T00:00Z, 2026-11-01T23:00Z)`, que contiene los 189. El cursor es el 20.º aviso, el último de la primera página.
- **Solo un extremo:** sin `createdTo`, el servicio pone como fin `9999-12-31T00:00Z`; sin `createdFrom`, pone como inicio `0001-01-01T00:00Z` (`NotificationService.MIN_CREATED_AT` y `MAX_CREATED_AT`).

## Resultados

| Caso | Plan concreto | Filas devueltas | Buffers | Tiempo | Plan genérico |
|---|---|---|---|---|---|
| Día, primera página | `Index Scan` sobre `notifications_recipient_created_idx`, sin `Sort` | 4 | 7 | 0,41 ms (en frío) | `Index Scan`, sin `Sort`, 0,03 ms |
| Día, con cursor | `Index Scan`, sin `Sort`; el cursor como `Filter` (2 filas descartadas) | 2 | 7 | 0,02 ms | `Index Scan`, sin `Sort`, 0,02 ms |
| Año, primera página | `Index Scan`, sin `Sort` | 21 | 14 | 0,03 ms | `Index Scan`, sin `Sort`, 0,03 ms |
| Año, con cursor | `Index Scan`, sin `Sort`; el cursor como `Filter` (20 filas descartadas) | 21 | 26 | 0,24 ms | `Index Scan`, sin `Sort`, 0,04 ms |
| Solo desde (2026-06-02 de Madrid) | `Bitmap Index Scan` del mismo índice + `Sort` top-N (45 filas) | 21 | 25 | 0,08 ms | `Index Scan`, sin `Sort`, 0,02 ms |
| Solo hasta (2026-03-01 de Madrid) | `Bitmap Index Scan` del mismo índice + `Sort` top-N (79 filas) | 21 | 22 | 0,52 ms | `Index Scan`, sin `Sort`, 0,04 ms |

En los seis casos, `Index Cond` lleva `recipient_id` y los dos extremos del rango: PostgreSQL solo recorre el tramo del rango de ese usuario.

## Conclusión

- **Se cumple el criterio 13 en los cuatro casos de la spec** (un día y un año, primera página y con cursor): `Index Scan` sobre `notifications_recipient_created_idx`, sin `Sort`, y del orden de `pageSize + 1` filas leídas. No hace falta índice nuevo.
- **Con un solo extremo**, el plan concreto usa el mismo índice como bitmap y ordena en memoria las filas del rango (top-N, 35 kB), porque estima pocas filas (11 y 16, frente a 45 y 79 reales). El plan genérico vuelve al `Index Scan` sin `Sort`. El coste está acotado por los avisos de un solo usuario dentro del rango (como mucho, 189 en esta base), y tarda menos de 1 ms. No se propone índice: no faltan columnas en el índice; solo cambia la estimación del planificador.
- **El cursor se aplica como `Filter`**, no en `Index Cond`: en la página *k*, el índice recorre las filas de las páginas anteriores del rango y las descarta (20 en la segunda página del año). Es lo mismo que hace la consulta sin filtro de la spec 003, y el filtro por fechas lo reduce, porque solo recorre el tramo del rango.
