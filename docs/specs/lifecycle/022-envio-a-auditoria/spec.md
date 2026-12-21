---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-21
---

# 022 · Envío de la auditoría al servicio

Issue: #244 · Diseño: [DD-003](../../../design-docs/DD-003-servicio-auditoria.md), paso 3 de la sección 9 · ADR-0022, ADR-0023, ADR-0025

## Objetivo

El servicio de auditoría ya sabe recibir eventos (spec [020](../020-servicio-auditoria-minimo/spec.md)), pero nadie se los envía. Con esta spec, el monolito le envía cada acción auditada y la sigue guardando en `audit_logs`. Un script compara los dos registros, para poder retirar `audit_logs` más adelante sin perder nada.

Se puede enseñar así: validar una incidencia y ver su registro en las dos bases de datos.

## Cómo funciona

1. Un módulo publica `AuditableAction`, como hoy. No cambia ningún publicador.
2. `AuditLogListener` la guarda en `audit_logs`, como hoy.
3. Un listener nuevo la envía al servicio con el canal común (`ServiceDeliveryClient`, spec [shared/004](../../shared/004-canal-de-entrega-entre-servicios/spec.md)).

Cada listener tiene su propia fila en el registro de eventos. Si el servicio está caído, solo queda pendiente el envío, y el reenvío periódico lo repite hasta que llega.

## Alcance

- Incluye:
  - El listener de envío y la propiedad `urbanpulse.audit.mode` (ADR-0022), que lo activa.
  - La configuración del backend en Docker Compose.
  - El script de comparación.
- Fuera de alcance:
  - Copiar lo que ya había en `audit_logs`, leer del servicio y retirar la tabla (DD-003, paso 6).
  - Tablas resumen y panel (pasos 4 y 5).
  - Las pruebas de resiliencia con carga (paso 7).
  - Cambios en `services/audit` o en el canal común.

## Criterios de aceptación

### Envío

1. Dado el modo `remote`, cuando se confirma la transacción de una acción auditada, entonces el servicio recibe un sobre con el mismo `eventId`, y la acción se guarda también en `audit_logs`.
2. Dada una acción cuya transacción se deshace, entonces no se envía nada.
3. Dado el servicio caído, cuando se hacen N acciones, entonces todas terminan bien y se guardan en `audit_logs`. Cuando el servicio vuelve, recibe las N sin intervención de nadie.
4. Dado un servicio que guarda el evento y se corta antes de responder, cuando se reenvía, entonces lleva el mismo `eventId`. El servicio ya descarta el repetido (spec 020).
5. Dado un envío en marcha, entonces no hay ninguna transacción abierta: un servicio lento no retiene conexiones de la base de datos.
6. Dado el modo `local`, que es el valor por defecto, entonces no se envía nada, no queda nada pendiente y `audit_logs` funciona como hoy.

### Contenido del sobre

7. Dada una acción de un ciudadano, entonces `actor` lleva su id y el rol `CITIZEN`, y `name` va vacío. Su nombre ni siquiera se consulta (RQ-6).
8. Dada una acción del personal, entonces `actor` lleva id, rol y nombre. Si es del sistema (`actorId` nulo), todo `actor` es nulo.
9. Dada una acción sobre una incidencia, entonces va `incidentUuid`, y el id numérico de la incidencia no aparece en ningún campo estructurado. Si no es sobre una incidencia, `data` lleva `resourceType` y `resourceId`.
10. Dada una acción con cambio de estado o con detalle, entonces `data` lleva `fromStatus` y `toStatus`, o `detail`. Lo que no existe no se envía.

### Comparación

11. Dados dos registros iguales desde una fecha, cuando se ejecuta el script, entonces dice cuántos eventos ha comparado, que no hay diferencias, y termina con código 0.
12. Dado un evento que falta, que sobra o que tiene un campo distinto, entonces el script muestra su `eventId`, el tipo de diferencia y el nombre de los campos, y termina con código 1. Nunca muestra textos ni nombres.
13. Dado un evento todavía pendiente en el registro de eventos, entonces sale como "en camino", no como diferencia, y el script termina con código 2: hay que repetirlo más tarde.
14. Dado un evento que falta porque el servicio lo rechazó (`failed_events`), entonces sale como "rechazado" y cuenta como diferencia.

## Contrato

No cambia ninguna API: ni la del monolito ni la del servicio.

| `AuditableAction` | Sobre (`EventEnvelope`) |
|---|---|
| `eventId` | `eventId`, el mismo |
| `action` | `type` |
| (fijo) | `version`: 1 |
| `occurredAt` | `occurredAt`, recortado a microsegundos como en `audit_logs` |
| `incidentUuid` | `incidentUuid` |
| `actorId` | `actor`: el id, con el rol y el nombre de `UserDirectory` |
| `fromStatus`, `toStatus`, `detail` | `data`, con los mismos nombres |
| `resourceType`, `resourceId` | `data`, solo si no hay `incidentUuid`. Si el recurso es `INCIDENT`, va sin `resourceId` |

`INCIDENT` va sin `resourceId` porque el id numérico de una incidencia no sale del monolito: fuera solo se identifica por su UUID (ADR-0023).

### Configuración

| Variable | Por defecto | En Docker Compose |
|---|---|---|
| `URBANPULSE_AUDIT_MODE` (`urbanpulse.audit.mode`) | `local` | `remote` |
| `URBANPULSE_DELIVERY_AUDIT_URL` (ya existe) | vacía | `http://audit-service:8080/internal/v1/audit-events` |
| `AUDIT_SERVICE_KEY` (ya existe, secreto) | vacía | La misma variable que usa `audit-service` |

- `local`: solo se guarda en `audit_logs`. `remote`: además se envía.
- Con `remote` y sin URL o clave, la aplicación arranca, los envíos quedan pendientes y el error nombra la variable que falta (ya lo hace el canal).
- El backend no espera a `audit-service` para arrancar: tiene que funcionar con él caído.

## Cómo se comparan los dos registros

Un script lee los dos registros desde una fecha, los cruza por `eventId` y dice si falta, sobra o cambia algo:

`node scripts/audit-compare/compare.mjs --since <instante>`

| Código de salida | Qué significa |
|---|---|
| 0 | Los dos registros son iguales |
| 1 | Hay diferencias: algo falta, sobra, es distinto o fue rechazado |
| 2 | No hay diferencias, pero quedan eventos en camino: se repite más tarde |

Detalles:

- **Cómo lee:** con `psql` dentro de cada contenedor y solo con `SELECT`. Las tablas están en bases distintas y no se pueden cruzar con SQL.
- **Desde cuándo:** `--since` es obligatorio. Se pone un instante posterior a activar `remote`, porque lo anterior solo está en `audit_logs`.
- **Hasta cuándo:** un minuto antes de ejecutarlo, para no contar acciones a medio guardar.
- **En qué orden:** primero `audit_logs`, los pendientes y los rechazados, en una sola consulta; después, el servicio. Así, un evento que llega entre las dos lecturas no sale como falta.
- **Qué campos:** tipo, fecha, id del actor, UUID de la incidencia, estados y recurso (este último, solo si no es una incidencia).
- **El detalle:** se compara su huella MD5, calculada en cada base. Si el texto ya se borró del servicio, no se compara.
- **Qué no se compara:** el rol y el nombre del actor, porque `audit_logs` no los guarda. Los cubren los criterios 7 y 8.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: `shared.AuditableAction`, con un segundo listener.

## Datos (ADR-0005)

Sin migraciones ni tablas nuevas.

## Impacto en otros módulos

| Bloque | Qué pasa |
|---|---|
| `identity` (P1, Nacho) | El listener y el constructor del sobre son **clases nuevas** en `identity.audit`. Usan `UserDirectory.nameOf` y `roleOf` tal como están. No cambia ninguna clase existente, pero Nacho debe revisar la PR |
| `shared` (P1) | Se usa el canal sin cambiarlo. En `application.yml` se añade `urbanpulse.audit.mode` |
| `urbancontext` (P5, Juanjo) | `URBAN_CONTEXT_ASSET_SELECTED` no lleva todavía el UUID de la incidencia. Lo añade la PR #371, abierta. Hasta entonces ese evento llega sin saber de qué incidencia es |
| `incidents` y `search` | Nada |

El envío va en `identity` porque así lo fijan el ADR-0023 y `workspace.dsl`, y porque `shared` no puede depender de `identity` sin crear un ciclo.

## Supuestos

- [CONFIRMADO] Se sigue guardando en `audit_logs` durante la transición (DD-003, sección 9).
- [CONFIRMADO] El rol `CITIZEN` acompaña al id porque el contrato del servicio exige `actor.role` (spec 020). No identifica a la persona.
- [CONFIRMADO] El detalle puede llevar un texto escrito por un ciudadano, como el motivo de una reapertura. Se envía, y el servicio lo guarda aparte para poder borrarlo (DD-003, 7.3).
- [CONFIRMADO] El id numérico de una incidencia no sale del monolito (ADR-0023).
- [INFERIDO] El rol y el nombre son los del momento del envío, no los de la acción. Solo se notaría si cambian mientras el servicio está caído.
- [INFERIDO] Si el actor no existe en `users`, se envía su id con el rol `UNKNOWN`. Perder el registro sería peor, y sin rol el servicio lo rechazaría.
- [INFERIDO] Al pasar de `remote` a `local`, lo pendiente se queda en el registro de eventos y se envía al volver a `remote`. Mientras tanto puede saltar la alerta de eventos antiguos (DD-007).

## Decisiones

- **Cuándo se da por buena la comparación:** con tres ejecuciones en días distintos que terminen con código 0, una de ellas después de parar y arrancar el servicio. Es la condición para empezar el paso 6 del DD-003.
- **`remote` es el valor por defecto en Docker Compose.** Es lo que se entrega, y la versión final se mide así, con `audit-service` levantado. `local` solo sirve como condición extra para ver cuánto cuesta el envío: se pone `urbanpulse.audit.mode` en el `springApplicationJson` de la condición, que el kit de medición guarda en `meta.json`.
- **No se espera a la PR #371.** Mientras falte ese UUID, falta en los dos registros, y la comparación no cambia.

## Preguntas abiertas

Ninguna.
