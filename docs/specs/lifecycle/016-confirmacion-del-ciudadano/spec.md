---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12]
autor: Jose Javier
fecha: 2026-12-08
---

# 016 · El ciudadano confirma la resolución

Issue: #228 · Cierra la deuda D-L17 · Depende de las specs `lifecycle/001` (cambios de estado), `lifecycle/003` (avisos), `lifecycle/006` (cierre por plazo), `lifecycle/014` (métrica) y `frontend/002` ("Reabrir" del ciudadano), todas implementadas.

> **Nota (2026-12-27):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) cambia la decisión 7: el texto de la auditoría lleva solo el motivo, y los estados van en sus campos.

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) cambia la decisión 9, el criterio 13 y el contrato de `:close`. La tarjeta pregunta "¿Se ha arreglado?", con "Sí, está arreglada" y "No, reabrir". Al confirmar avisa de que ya no se podrá reabrir, y `:close` lleva motivo.

> **Nota (2026-12-29):** la spec [`lifecycle/029`](../029-avisar-a-todos-los-reportantes/spec.md) cambia las decisiones 4 y 5. Puede confirmar cualquier ciudadano con un reporte en la incidencia, y los demás reciben el aviso del cierre. La respuesta trae su propio reporte.

## Objetivo

Que el ciudadano que reportó una incidencia pueda decir, cuando está `RESOLVED`, si el problema está arreglado: si lo confirma, se cierra; si no, la reabre con un motivo. Hoy solo puede reabrirla, y la incidencia se cierra sin que confirme nada (D-L17).

## De dónde sale cada cosa

- **Del enunciado (apuntes):** las transiciones `RESOLVED → CLOSED` y `RESOLVED → REOPENED`, que el cierre llega "después de verificación" sin decir quién verifica, y que los cambios de estado respetan las transiciones permitidas y quedan auditados (RF12).
- **De las reglas del proyecto:** todo lo demás. Quién verifica (el ciudadano, además del operador y del plazo), la acción `:confirm` (ADR-0008), el orden de los errores (401 → 403 → 404 → 409, como `:reopen` en la spec 001), el `StatusChange`, el evento, la auditoría (spec 002, decisión 14), los avisos (spec 003), la métrica (spec 014) y la pantalla (spec `frontend/002`).

## Alcance

- Incluye:
  - Una acción nueva, `POST /api/v1/incidents/{id}:confirm`, solo para el ciudadano que reportó la incidencia, que la pasa de `RESOLVED` a `CLOSED`.
  - "No está resuelta" es el `:reopen` que ya existe (spec 001): el ciudadano dueño, desde `RESOLVED`, con motivo obligatorio. No cambia.
  - En el detalle de la incidencia del ciudadano, junto a "Reabrir incidencia", un botón para confirmar la resolución.
  - Cerrar D-L17.
- Fuera de alcance:
  - Quitar `:close` al operador o cambiar el cierre por plazo (spec 006).
  - Avisar al ciudadano antes del cierre por plazo o cambiar el plazo (D-L16).
  - Un comentario o valoración al confirmar: `:confirm` no lleva cuerpo.
  - Avisos nuevos al operador o al técnico (decisión 5).
  - Cambios en la lista "Mis incidencias": ya muestra el estado y la confirmación se hace desde el detalle.

## Decisiones de diseño

1. **Tres caminos a `CLOSED` desde `RESOLVED`, sin prioridad entre ellos: gana el primero.** El ciudadano confirma (`:confirm`), el operador cierra (`:close`, spec 001) o pasa el plazo (spec 006). Todos validan la transición con `IncidentService.changeStatus`, que lee la incidencia con bloqueo: el segundo recibe 409 `INVALID_STATUS_TRANSITION`, y la tarea del plazo lo ignora (spec 006, decisión 5). Se conserva `:close` porque el enunciado no dice quién verifica y quitarlo rompería el contrato y el panel del personal (issue #228, "Alternativas"); el plazo sigue siendo lo que cierra la incidencia si el ciudadano no responde.
2. **El cierre por plazo no cambia.** Una incidencia confirmada tiene como último cambio un `CLOSED`, así que deja de ser candidata sola (spec 006, decisión 4). Una reabierta, igual. No hace falta tocar `AutoCloseTask` ni `closeResolvedByDeadline`.
3. **`:confirm` es una acción nueva del enum `LifecycleAction`**, `CONFIRM`, con destino `CLOSED`, sin motivo y solo con el rol `CITIZEN`. Reutiliza el camino común de las demás (`applyTransition`): `StatusChange`, `IncidentStatusChanged`, auditoría y métrica salen de ahí sin código nuevo. No se reutiliza `CLOSE` porque sus roles son otros y la auditoría debe distinguir quién cerró.
4. **Permisos y orden de los errores, como `:reopen`.** Primero el rol con `requireAnyRole(CITIZEN)`: sin token 401; `OPERATOR`, `TECHNICIAN`, `ADMIN` o `AUDITOR` (ADR-0021, que no hereda permisos), 403 `FORBIDDEN`. Después la propiedad con `IncidentService.findForCurrentUser`: a un ciudadano que no es el autor se le responde **404** `INCIDENT_NOT_FOUND`, igual que si no existiera, como en `:reopen`, el historial y `incidents` (spec 001, decisión 5; `incidents`, decisión 2). Por último el estado: fuera de `RESOLVED`, 409 `INVALID_STATUS_TRANSITION`. La issue habla de 403 a "otro usuario", pero se decide 404 para otro ciudadano, como `:reopen`: así `:confirm` no revela que la incidencia existe ni se comporta distinto de las demás acciones del ciudadano.
5. **Sin avisos nuevos.** El actor es el ciudadano dueño, así que el listener de la spec 003 no le avisa de lo que acaba de hacer (decisión 2 de la 003). Confirmar no pide ninguna acción al personal: el técnico ya terminó y el operador no tiene nada que hacer con una incidencia cerrada. La reapertura del ciudadano tampoco avisa hoy a nadie del personal, y avisar al operador al reabrir queda fuera de esta spec: no es de esta deuda y, si se quiere, irá en una issue aparte que cambie la spec 003.
6. **El `StatusChange` lleva un motivo fijo**, `Resolución confirmada por el ciudadano`, como el cierre por plazo lleva el suyo (spec 006). Así el historial que ve el ciudadano y el personal distingue la confirmación de un `:close` sin abrir la auditoría. El actor es el ciudadano.
7. **Auditoría con un código propio, `INCIDENT_CONFIRMED`**, y el detalle de siempre (`RESOLVED → CLOSED. Motivo: …`, `LifecycleAudit`). `audit_logs.action` es `varchar(64)` sin lista cerrada: no hace falta migración.
8. **La métrica de la spec 014 sale sola.** `applyTransition` llama a `StatusChangeMetrics.countAfterCommit(CLOSED)`, que sube `incident_status_changes_total{to_status="CLOSED"}` en el `afterCommit`. Un 403, 404 o 409 deshace la transacción o no llega a guardar, y no cuenta nada. No hay etiqueta nueva: la spec 014 prohíbe etiquetar por acción o actor.
9. **Frontend: la tarjeta "¿Sigue igual?" del detalle gana el botón de confirmar.** `ReopenAction` (de P3, en `frontend/src/features/lifecycle/`) muestra "Sí, está resuelta" (texto decidido, con el título "¿Sigue igual?") con el "¿Seguro?" de `ConfirmForm` (spec `frontend/002`, decisión 5) y, al lado, el "Reabrir incidencia" con motivo de siempre. Tras el éxito, un aviso "Gracias, la incidencia queda cerrada." y se recarga el detalle (`onChanged`). `IncidentActions` (montaje de P5) ya mantiene la tarjeta tras el éxito con el mismo `onChanged`, así que no se toca. `runAction` acepta `'confirm'` como acción sin cuerpo, y los errores salen con `lifecycleMessages`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Entre corchetes, el tipo de test.

1. Dado una incidencia `RESOLVED` de un ciudadano, cuando ese ciudadano hace `:confirm`, entonces responde 200 con la incidencia en `CLOSED`, se guarda un `StatusChange` `RESOLVED → CLOSED` con su `actorId` y el motivo `Resolución confirmada por el ciudadano`, y se publica `IncidentStatusChanged` con el mismo actor. [unitario y de integración con Testcontainers]
2. Dado esa confirmación, cuando se consulta `audit_logs`, entonces hay una fila `INCIDENT_CONFIRMED` con el ciudadano como actor, `resourceType` `INCIDENT` y el id de la incidencia. [integración]
3. Dado esa confirmación, cuando el ciudadano consulta sus notificaciones, entonces no tiene ningún aviso nuevo de ese cambio. [integración]
4. Dado un `:confirm` cuya transacción hace commit, cuando se lee el contador, entonces `incident.status.changes{to_status=CLOSED}` ha subido en 1; dado un `:confirm` que acaba en 409, entonces no sube. [integración, como los de la spec 014]
5. Dado una incidencia que no está en `RESOLVED` (por ejemplo `IN_PROGRESS` o ya `CLOSED`), cuando su dueño hace `:confirm`, entonces responde 409 `INVALID_STATUS_TRANSITION` en ProblemDetail, no cambia el estado y no se guarda `StatusChange`. [unitario y web]
6. Dado una incidencia `RESOLVED`, cuando hace `:confirm` un `OPERATOR`, un `TECHNICIAN`, un `ADMIN` o un `AUDITOR`, entonces responde 403 `FORBIDDEN` y no cambia nada. [web]
7. Dado una incidencia `RESOLVED` de otro ciudadano, cuando un ciudadano hace `:confirm`, entonces responde 404 `INCIDENT_NOT_FOUND` y no cambia nada; y si la incidencia no existe, también 404. [unitario y web]
8. Dado una petición sin token o con un token no válido, cuando se llama a `:confirm`, entonces responde 401; y con un `{id}` que no es un número, 400 `MALFORMED_REQUEST`. [web]
9. Dado una incidencia `RESOLVED` de un ciudadano, cuando ese ciudadano hace `:reopen` sin motivo, entonces responde 422 `VALIDATION_ERROR` y no cambia nada; con motivo, pasa a `REOPENED` (comportamiento de la spec 001, que esta spec no cambia y vuelve a comprobar desde el flujo del ciudadano). [web]
10. Dado una incidencia que el ciudadano confirma, cuando después se ejecuta la tarea del cierre por plazo, entonces no la toca (su último cambio ya no es `RESOLVED`); y dado una incidencia `RESOLVED` que el ciudadano no confirma ni reabre, cuando pasa el plazo, entonces se cierra como hasta ahora, con actor nulo. [integración]
11. Dado una incidencia que el operador cierra con `:close`, cuando después el ciudadano hace `:confirm`, entonces responde 409 `INVALID_STATUS_TRANSITION`; y `:close` del operador sigue funcionando desde `RESOLVED` como en la spec 001. [integración]
12. Dado `docs/api/openapi.json`, cuando se ejecuta `OpenApiContractTest`, entonces incluye `POST /api/v1/incidents/{id}:confirm` con la respuesta 200 `IncidentResponse` y los errores 400, 401, 403, 404 y 409 documentados como el resto de acciones de `lifecycle` (spec 007). [contrato]
13. Dado el ciudadano dueño en el detalle de su incidencia `RESOLVED`, cuando pulsa "Sí, está resuelta" y confirma en el "¿Seguro?", entonces se llama a `POST /incidents/{id}:confirm` (simulado con MSW), se muestra "Gracias, la incidencia queda cerrada." y se recarga el detalle; si cancela, no se llama a la API. [frontend, Vitest + MSW]
14. Dado que `:confirm` responde 409 (por ejemplo, ya la cerró el operador o el plazo), cuando el ciudadano confirma, entonces se muestra el mensaje de `lifecycleMessages` para `INVALID_STATUS_TRANSITION` y no el de éxito. [frontend, Vitest + MSW]
15. Dado el detalle de una incidencia que no está en `RESOLVED`, o que no es del ciudadano, o visto por el personal, entonces no aparece el botón de confirmar (los mismos casos en los que hoy no aparece "Reabrir"). [frontend, Vitest]

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:confirm` | CITIZEN (solo el que la reportó) | — (sin cuerpo) | 200 `IncidentResponse` | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN` (otro rol), 404 `INCIDENT_NOT_FOUND` (no existe o es de otro ciudadano), 409 `INVALID_STATUS_TRANSITION` (no está en `RESOLVED`) o `INCIDENT_LOCKED` |
| POST | `/api/v1/incidents/{id}:reopen` | CITIZEN (solo el suyo), OPERATOR | `StatusChangeRequest` | 200 `IncidentResponse` | Sin cambios (spec 001) |
| POST | `/api/v1/incidents/{id}:close` | OPERATOR | — | 200 `IncidentResponse` | Sin cambios (spec 001) |

Todos los errores, en ProblemDetail con `code` y `requestId` (spec `identity/002`). `IncidentResponse` es el de `incidents`, sin cambios. Se documenta en el controlador como las demás acciones (spec 007) y se regenera la instantánea de `docs/api/openapi.json`.

```java
// LifecycleAction: destino CLOSED, sin motivo, código de auditoría propio, solo CITIZEN
CONFIRM(IncidentStatus.CLOSED, false, "INCIDENT_CONFIRMED", Role.CITIZEN)

// StatusChangeService
@Transactional
public IncidentResponse confirm(Long incidentId)
```

## Eventos (ADR-0004)

- Publica: `IncidentStatusChanged` (`RESOLVED → CLOSED`, actor el ciudadano) y `AuditableAction` (`INCIDENT_CONFIRMED`), los dos ya existentes y en la misma transacción, por el camino común.
- Consume: nada nuevo. Los consumidores de `IncidentStatusChanged` (avisos de la spec 003 y la tabla resumen de `search`, ADR-0019) ya tratan un `CLOSED` y no necesitan saber quién cerró.

## Datos (ADR-0005)

Ninguno: ni tablas, ni columnas, ni migraciones, ni índices. El `StatusChange` y la fila de auditoría usan las tablas actuales.

## Impacto en otros módulos

- **`incidents` (P2):** ninguno. Se usan `IncidentService.findForCurrentUser` y `changeStatus`, como en `:reopen`; `IncidentStatus.canTransitionTo` ya admite `RESOLVED → CLOSED`.
- **`identity` (P1):** una línea en `frontend/src/features/identity/admin/adminMessages.ts` (`INCIDENT_CONFIRMED: 'Resolución confirmada por el ciudadano'`) para que la pantalla de auditoría muestre la etiqueta. La revisa P1.
- **`search` (P4):** ninguno. Su listener ya trata `CLOSED`.
- **Frontend del detalle (P5):** ninguno; `IncidentActions` no cambia (decisión 9).
- **PR #330 (plazo de cierre por categoría, `lifecycle`):** su aviso previo al cierre dice "si no la reabres". Con `:confirm` debe decir "confírmala o reábrela". La PR que entre segunda en `develop` ajusta el texto (revisión de Nacho del 2026-12-08).

## Supuestos

- `[CONFIRMADO]` La acción es `:confirm`, solo para quien la reportó, desde `RESOLVED`, y el operador mantiene `:close` (issue #228).
- `[CONFIRMADO]` Si el ciudadano no responde, la incidencia se sigue cerrando por plazo (issue #228 y spec 006).
- `[CONFIRMADO]` "No está resuelta" es `:reopen`, que ya admite al ciudadano dueño con motivo obligatorio (spec 001 y `StatusChangeService.reopen`).
- `[CONFIRMADO]` Un ciudadano que no es el autor recibe 404 y no 403, como en `:reopen` y en `incidents`, para no revelar que la incidencia existe. El 403 es para los demás roles (decisión 4).
- `[CONFIRMADO]` Confirmar no necesita aviso al personal, y el aviso al operador al reabrir queda fuera (decisión 5).
- `[INFERIDO]` El cambio de frontend cabe en `ReopenAction` sin tocar `IncidentActions`, porque el estado que mantiene la tarjeta tras el éxito sale del mismo `onChanged` (decisión 9).

## Preguntas abiertas

Ninguna. El 404 para otro ciudadano está resuelto en la decisión 4, el aviso al operador al reabrir en la decisión 5 y los textos de los botones en la decisión 9.
