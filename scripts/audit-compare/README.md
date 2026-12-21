# Comparación de los dos registros de auditoría

Cruza por `eventId` lo que hay en `audit_logs` (monolito) y en el servicio de auditoría, y dice si falta, sobra o cambia algo (spec [`lifecycle/022`](../../docs/specs/lifecycle/022-envio-a-auditoria/spec.md), issue #244). Solo lee: ejecuta `SELECT` con `psql` dentro de cada contenedor.

## Uso

Desde la raíz del repositorio, con `docker compose --profile app up -d`:

```bash
node scripts/audit-compare/compare.mjs --since 2026-12-21T09:00:00Z
```

`--since` es obligatorio y lleva zona. Pon un instante posterior a activar `remote`: lo anterior solo está en `audit_logs`. Compara hasta un minuto antes de ejecutarlo.

La salida solo lleva `eventId`, el tipo de diferencia y los nombres de los campos, con 50 como mucho de cada tipo.

| Código de salida | Qué significa |
|---|---|
| 0 | Los dos registros son iguales |
| 1 | Hay diferencias: algo falta, sobra, es distinto o fue rechazado |
| 2 | No hay diferencias, pero quedan eventos en camino: repítelo más tarde |
| 64 | Parámetros no válidos |
| 70 | No se ha podido comparar (por ejemplo, un contenedor parado) |

Variables opcionales: `DB_USER` y `DB_NAME` (por defecto, `urbanpulse`) y `AUDIT_DB_USER` (`audit`). El script no lee `.env`: si las cambias allí, ponlas también en el entorno.

## Límites

- Los datos cargados por SQL ([`scripts/volume-data`](../volume-data/README.md)) no pasan por el monolito: si sus fechas caen después de `--since`, salen como falta.
- Si el texto de un detalle ya se borró del servicio, el detalle de ese evento no se compara.
- El rol y el nombre del actor no se comparan: `audit_logs` no los guarda.

## Tests

```bash
node --test 'scripts/audit-compare/**/*.test.mjs'
```
