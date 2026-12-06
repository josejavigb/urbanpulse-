---
estado: aprobada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF10]
autor: Jose Javier
fecha: 2026-12-05
---

# 011 · Evento de cambio de prioridad

Issue: #257 · Lo consume el panel de operación del DD-006 (Javi, 7.2)

## Objetivo

Que otros módulos sepan cuándo cambia la prioridad de una incidencia y cuál es la actual, sin leer la auditoría. El primer consumidor es la tabla de resumen del panel de operación (DD-006, 7.2 y 7.3), que guarda la prioridad actual de cada incidencia para los indicadores (RF15 y RF17).

## Por qué hace falta ahora

Hoy, un cambio de prioridad (spec `lifecycle/004`) solo publica `shared.AuditableAction`. La spec 004 dejó fuera un evento de dominio porque nadie lo escuchaba. Ahora sí hay quien lo escuche: el DD-006 lo pide en la tabla "Eventos que necesita la tabla de resumen" (7.2).

Leer la auditoría no sirve (alternativa descartada en la issue): mezclaría el registro de quién hizo qué con el estado actual, y la auditoría saldrá del monolito (DD-003).

## Alcance

- Incluye:
  - El evento público `IncidentPriorityChanged` en el paquete raíz de `lifecycle`.
  - Publicarlo en `PriorityService.setPriority`, en la misma transacción que el `AuditableAction` que ya se publica, y solo si la prioridad cambia de verdad.
  - Tests unitarios y de integración de la publicación.
- Fuera de alcance:
  - El consumidor: el proyector y la tabla `incident_facts` de `search` son del DD-006 (Javi), en su propia spec.
  - El ADR que permita a `search` escuchar eventos de `lifecycle` (ver "Impacto en otros módulos").
  - Cambiar la auditoría, el historial (`priority_changes`) o el contrato REST. No hay endpoints ni migraciones nuevos.
  - Avisar al ciudadano de los cambios de prioridad: siguen siendo valoraciones internas del personal (spec `lifecycle/004`).
  - Rellenar el panel con las prioridades que ya existen: lo hace el relleno inicial de `search` (DD-006, 7.3), no un reenvío de eventos.

## Decisiones de diseño

1. **Un evento de dominio propio, no reutilizar `AuditableAction`.** La auditoría es un registro para el `ADMIN` con un detalle en texto ("MEDIUM → URGENT"); el panel necesita datos tipados. Además, la auditoría saldrá del monolito (DD-003).
2. **Mismos datos que el cambio guardado.** `IncidentPriorityChanged` se construye con el `PriorityChange` ya guardado: `oldPriority`, `newPriority`, `actorId` e `occurredAt = createdAt`. Así el evento, el historial y la auditoría cuentan lo mismo y con el mismo instante.
3. **Sin el motivo.** El panel no lo necesita, y el motivo es una valoración interna que ya está en `priority_changes` (como la decisión 9 de la spec 004 con la auditoría). Si un consumidor lo necesita, lo lee del historial.
4. **Solo si la prioridad cambia de verdad.** Las reglas no cambian (spec 004, decisiones 5 y 10): fijar la misma prioridad responde 409 `PRIORITY_UNCHANGED` y una incidencia en estado final, 409 `INCIDENT_NOT_ACCEPTING_PRIORITY`. En esos casos, y en los 401, 403, 404 y 422, no se publica nada, igual que la auditoría.
5. **En la misma transacción que la auditoría.** Se publica en `setPriority`, después de guardar el `PriorityChange` y junto al `AuditableAction`. Los consumidores lo reciben con `@ApplicationModuleListener` después del commit (ADR-0004): si la transacción se deshace, no llega a ninguno.
6. **Entrega al menos una vez.** El registro JDBC de publicaciones (ADR-0004, #82) reenvía al arrancar las publicaciones incompletas. Cada consumidor debe ser idempotente y tolerar que lleguen desordenados. El DD-006 (7.4) ya lo resuelve así: actualiza la prioridad solo si `occurredAt` es posterior a su `priority_at`.
7. **El orden lo da `occurredAt`.** Dos cambios de la misma incidencia nunca se solapan: `changePriority` lee la incidencia con bloqueo de fila (spec 004, decisión 7), así que el segundo empieza después del commit del primero y su `occurredAt` es posterior.
8. **`actorId` nunca es nulo.** Solo un `OPERATOR` fija la prioridad; no hay cambio de prioridad del sistema (a diferencia del cierre por plazo de la spec 006). `oldPriority` es nula cuando la incidencia no tenía prioridad.
9. **Los campos del evento bastan al panel.** Javi lo confirmó en su revisión de la #289 (2026-12-05): el panel solo usa `incidentId`, `newPriority` y `occurredAt` (este, para descartar repetidos o atrasados contra `priority_at`), y no necesita el id del `PriorityChange` ni el motivo. El evento mantiene `oldPriority` y `actorId`: salen del mismo `PriorityChange` sin coste y siguen el patrón de `IncidentStatusChanged` (`fromStatus`, `actorId`).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado una incidencia sin prioridad, cuando un `OPERATOR` fija `HIGH` y se confirma, entonces se publica un `IncidentPriorityChanged` con el id de la incidencia, `oldPriority` nula, `newPriority = HIGH`, el `actorId` del operador y `occurredAt` igual al `createdAt` del `PriorityChange` guardado. *Test unitario de `PriorityService` y test de integración.*
2. Dado una incidencia con `MEDIUM`, cuando un `OPERATOR` la cambia a `URGENT` y se confirma, entonces se publica un `IncidentPriorityChanged` con `oldPriority = MEDIUM` y `newPriority = URGENT`. *Test unitario y test de integración.*
3. Dado una incidencia con `HIGH`, cuando un `OPERATOR` pide fijar `HIGH` otra vez, entonces responde 409 `PRIORITY_UNCHANGED` y no se publica ningún `IncidentPriorityChanged`. *Test unitario y test de integración.*
4. Dado una petición rechazada (401, 403, 404, 409 `INCIDENT_NOT_ACCEPTING_PRIORITY` o 422), cuando se envía, entonces no se publica ningún `IncidentPriorityChanged`. *Test unitario (401, 403, 404, 409) y test de integración (422).*
5. Dado que falla el guardado del cambio y se deshace la transacción, cuando un consumidor escucha `IncidentPriorityChanged` con `@ApplicationModuleListener`, entonces no recibe nada, y la prioridad de la incidencia no cambia. *Test de integración con un consumidor de prueba y el fallo forzado del criterio 8 de la spec 004.*
6. Dado un cambio de prioridad confirmado, cuando corre la transacción, entonces se publican un `IncidentPriorityChanged` y un `AuditableAction` `INCIDENT_PRIORITY_CHANGED` con el mismo actor y el mismo instante. *Test de integración.*
7. Dado un cambio confirmado, cuando un consumidor de prueba escucha con `@ApplicationModuleListener`, entonces lo recibe una vez, después del commit. *Test de integración.*

Las fronteras de módulo las sigue verificando `ModularityTests`: el evento está en el paquete raíz de `lifecycle` y solo usa `incidents.IncidentPriority`, que es pública.

## Contrato (ADR-0008)

Sin cambios en la API REST ni en `docs/api/openapi.json`.

## Eventos (ADR-0004)

- Publica:
  - `IncidentPriorityChanged` (nuevo), dentro de la transacción de `setPriority`.
  - `shared.AuditableAction` `INCIDENT_PRIORITY_CHANGED`, como hasta ahora.
- Consume: ninguno.

```java
// lifecycle (paquete raíz)
/**
 * Evento de dominio (ADR-0004): la prioridad de una incidencia ha cambiado (spec lifecycle/011). Se publica dentro de
 * la transacción del cambio y solo si la prioridad cambia. oldPriority es nula si la incidencia no tenía prioridad.
 */
public record IncidentPriorityChanged(Long incidentId, IncidentPriority oldPriority, IncidentPriority newPriority,
                                      Long actorId, Instant occurredAt) {
}
```

Los nombres siguen los de `PriorityChange` y `PriorityChangeResponse` (`oldPriority`, `newPriority`) y los de los otros eventos de `lifecycle` (`incidentId`, `actorId`, `occurredAt`).

## Datos (ADR-0005)

Ninguno. Sin migraciones. El registro de publicaciones (`event_publication`) ya existe (#82).

## Impacto en otros módulos

- **P4 (`search`), Javi:** consumirá el evento en el proyector de la tabla de resumen (DD-006, 7.2). Lo revisa en esta PR, para comprobar que el evento trae lo que necesita el panel.
  - Hoy, las reglas de módulos (`AGENTS.md`, ADR-0014) solo dejan a `search` usar de `lifecycle` `AssignmentService.incidentIdsAssignedTo`. Escuchar `IncidentPriorityChanged` (y `IncidentStatusChanged`, como pide el DD-006) necesita un ADR que amplíe esa dependencia. Lo escribo yo (José), porque amplía el ADR-0014 de lifecycle; es el mismo ADR que necesita la #258 (fechas de resolución y cierre para el relleno del panel). No bloquea esta spec: publicar el evento no crea ninguna dependencia nueva.
- **P2 (`incidents`):** ninguno. Se usa `IncidentPriority`, que ya es pública.
- **P1 (`identity`):** ninguno. La auditoría no cambia.

## Supuestos

1. `[CONFIRMADO]` La prioridad solo cambia por `PriorityService.setPriority` (spec 004): no hay otro sitio que tenga que publicar el evento.
2. `[CONFIRMADO]` El registro JDBC de publicaciones está activo (#82) y `@ApplicationModuleListener` es asíncrono y se ejecuta después del commit (#77, ADR-0004).
3. `[CONFIRMADO]` El DD-006 (7.3 y 7.4) solo guarda la prioridad actual y su instante (`priority`, `priority_at`) y ordena por el instante del evento.
4. `[CONFIRMADO]` El panel no necesita el motivo ni el id del `PriorityChange`: le basta con `occurredAt` para ordenar y descartar repetidos (decisiones 6 y 9, revisión de Javi en la #289).

## Deuda técnica que introduce esta spec

Ninguna.

## Preguntas abiertas

Ninguna. La de los campos del evento está resuelta en la decisión 9.
