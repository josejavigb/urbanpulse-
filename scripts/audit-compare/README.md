# Comparación de los dos registros de auditoría

Durante un tiempo, cada acción se guarda en dos sitios: en `audit_logs`, en la aplicación, y en el servicio de auditoría. Este script los compara y dice si falta, sobra o cambia algo. **Solo lee.**

Por qué existe: spec [`lifecycle/022`](../../docs/specs/lifecycle/022-envio-a-auditoria/spec.md).

## Uso

Desde la raíz del repositorio, con la aplicación arrancada con `docker compose --profile app up -d`:

```bash
node scripts/audit-compare/compare.mjs --since 2026-12-21T09:00:00Z
```

- **`--since` es obligatorio** y lleva la zona horaria. Tiene que ser posterior a activar el envío, porque lo anterior solo está en `audit_logs`.
- **Compara hasta un minuto antes** de ejecutarlo, para no contar acciones a medio guardar.
- **La salida nunca lleva textos ni nombres de personas:** solo el id del evento, qué le pasa y qué campos cambian, con 50 como mucho de cada tipo.

| Código de salida | Qué significa |
|---|---|
| 0 | Los dos registros son iguales |
| 1 | Hay diferencias: algo falta, sobra, es distinto o lo rechazó el servicio |
| 2 | No hay diferencias, pero quedan eventos en camino: se repite más tarde |
| 64 | Parámetros no válidos, o un `--since` posterior al momento hasta el que se compara |
| 70 | No se ha podido comparar, por ejemplo porque un contenedor está parado |

**Variables opcionales.** El script no lee `.env`: si las cambias allí, ponlas también en el entorno.

| Variable | Por defecto |
|---|---|
| `DB_USER` y `DB_NAME` | `urbanpulse` |
| `AUDIT_DB_USER` | `audit` |

## Límites

- **Los datos cargados por SQL** ([`scripts/volume-data`](../volume-data/README.md)) no pasan por la aplicación. Si sus fechas son posteriores a `--since`, salen como falta.
- **Los textos ya borrados** en el servicio no se comparan.
- **El rol y el nombre** de quien hizo la acción tampoco: `audit_logs` no los guarda.

## Tests

```bash
node --test 'scripts/audit-compare/**/*.test.mjs'
```
