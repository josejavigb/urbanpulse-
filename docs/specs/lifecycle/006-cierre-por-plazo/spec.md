---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12]
autor: Jose Javier
fecha: 2026-10-29
---

# 006 · Cierre automático de incidencias resueltas

Issue: #104 · Depende de la spec `lifecycle/001` (ya implementada), de `lifecycle/002` (#119, por la asignación activa en `StatusChangeService`) y de `lifecycle/003` para el aviso

## Objetivo

Que una incidencia resuelta se cierre sola si nadie la reabre en un plazo, y que ese cierre quede en el historial como una acción del sistema (RF12).

## Por qué hace falta

La spec `lifecycle/001` deja el cierre en manos del operador (`:close`). Si el operador no lo hace, hay dos huecos:

1. **Incidencias resueltas que no se cierran nunca:** quedan en `RESOLVED` indefinidamente aunque el ciudadano ya esté conforme.
2. **El ciudadano no tiene que hacer nada para darse por conforme:** si no está de acuerdo, usa `:reopen`. Si no hace nada, el plazo cierra la incidencia.

## Alcance

- Incluye:
  - Una tarea diaria que cierra las incidencias que llevan N días en `RESOLVED`.
  - El actor del cierre automático es el sistema: `status_changes.actor_id` pasa a admitir `null`, y `null` significa "Sistema".
  - El plazo N configurable.
- Fuera de alcance:
  - Avisar al ciudadano antes de que se cierre (deuda D-L16).
  - Un plazo distinto por categoría o departamento (deuda D-L16).
  - Que un comentario del ciudadano reinicie el plazo: si no está conforme, usa `:reopen`.
  - Una pantalla o endpoint para lanzar la tarea a mano.
  - Código del frontend.

## Decisiones de diseño

1. **El actor `null` es "Sistema".** `status_changes.actor_id` deja de ser obligatorio (migración nueva). `IncidentStatusChanged.actorId` y `StatusChangeResponse.actorId` pueden ser `null`. Solo el cierre automático guarda un actor nulo: el resto de acciones siguen exigiendo un usuario.
2. **El plazo cuenta desde que la incidencia pasa a `RESOLVED`.** Los comentarios no lo reinician. Si el ciudadano no está conforme, usa `:reopen`.
3. **N días, con la propiedad `urbanpulse.lifecycle.auto-close-days`, 7 por defecto.** La hora de la tarea, con `urbanpulse.lifecycle.auto-close-cron` (una vez al día, de madrugada, por defecto).
4. **Cómo se encuentran las candidatas:** con la tabla `status_changes`, que es de `lifecycle`. Una incidencia es candidata si su **último** `StatusChange` lleva a `RESOLVED` y su `createdAt` es anterior a `ahora − N días`. Así no se lee `incidents` ni se toca a P2, y una incidencia reabierta o ya cerrada queda fuera sola, porque su último cambio ya no es `RESOLVED`.
5. **Cada incidencia se cierra en su propia transacción**, a través de `IncidentService.changeStatus` (que valida la transición, no se duplica). Si responde 409 (por ejemplo, un operador la acaba de cerrar), se ignora y se sigue con las demás. Si una falla por otra causa, se registra en el log con el id de la incidencia y no impide cerrar las siguientes. Dentro de esa transacción, con la fila bloqueada, se vuelve a comprobar que el último cambio sigue siendo un `RESOLVED` anterior al corte: si alguien la reabrió y la volvió a resolver mientras corría la tarea, su plazo empieza de nuevo y no se cierra (decisión 10 del plan).
6. **La tarea no usa `CurrentUserService`:** no hay petición ni token, y `requireAnyRole` daría siempre 401. Hoy `StatusChangeService` no tiene ningún camino sin rol: el método privado `apply` lee `currentUserId()`. Se añade un método interno nuevo, `closeResolvedByDeadline` (package-private: solo lo ve la tarea, en el paquete raíz de `lifecycle`), sin rol y con el actor nulo, que solo llama la tarea, y `apply` pasa a recibir el actor (guía de `backend-module`).
7. **El planificador es `@Scheduled` de Spring**, sin tecnología nueva. `@EnableScheduling` ya está activo en `develop`, en `urbancontext.config.UrbanContextConfiguration` (P5). `lifecycle` lo declara también en una configuración propia para no depender de P5 (repetirlo no hace daño). Se retirará de aquí si pasa a `shared`.
8. **El aviso al ciudadano sale solo:** el cierre publica `IncidentStatusChanged` como cualquier otro, y el listener de la spec `lifecycle/003` avisa al ciudadano. Como el actor es `null`, no es el ciudadano y el aviso se crea.
9. **Pruebas sin esperar al reloj:** se inyecta un `java.time.Clock` y se llama al método de la tarea directamente.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado una incidencia cuyo último cambio es `RESOLVED` de hace más de N días, cuando se ejecuta la tarea, entonces pasa a `CLOSED`, se guarda un `StatusChange` `RESOLVED → CLOSED` con `actorId` nulo y se publica `IncidentStatusChanged`.
2. Dado una incidencia resuelta hace menos de N días, cuando se ejecuta la tarea, entonces no cambia.
3. Dado una incidencia resuelta que se reabrió después, cuando se ejecuta la tarea, entonces no se cierra (su último cambio ya no es `RESOLVED`).
4. Dado un comentario del ciudadano en una incidencia resuelta, cuando se ejecuta la tarea pasado el plazo, entonces se cierra igualmente: el comentario no reinicia el plazo.
5. Dado una incidencia que un operador cierra justo antes de que lo haga la tarea, cuando la tarea intenta cerrarla, entonces recibe 409, lo ignora y sigue con las demás.
6. Dado que cerrar una incidencia falla por otra causa, cuando se ejecuta la tarea, entonces las demás candidatas se cierran igualmente y el fallo queda en el log con el id de la incidencia.
7. Dado el cierre automático, cuando el ciudadano consulta sus notificaciones, entonces tiene el aviso del cambio de estado (spec `lifecycle/003`).
8. Dado el historial de estados de una incidencia cerrada por el sistema, cuando lo consulta el personal o su dueño, entonces el último cambio tiene `actorId` nulo.
9. Dado una incidencia resuelta hace más de N días, cuando la tarea se ejecuta dos veces seguidas, entonces la incidencia se cierra una sola vez.
10. Dado `urbanpulse.lifecycle.auto-close-days` con otro valor, cuando se ejecuta la tarea, entonces el plazo cambia en consecuencia.
11. Dado una incidencia candidata que se reabre y se vuelve a resolver mientras se ejecuta la tarea, cuando la tarea intenta cerrarla, entonces no se cierra, porque su último `RESOLVED` ya no es anterior al corte.

## Contrato (ADR-0008)

Sin endpoints nuevos. Cambian dos contratos existentes (hay que regenerar `docs/api/openapi.json` si el esquema cambia):

- `StatusChangeResponse.actorId` (spec `lifecycle/001`) puede ser `null`: significa "Sistema".
- `IncidentStatusChanged.actorId` puede ser `null`.

## Eventos (ADR-0004)

- Publica: `IncidentStatusChanged` (spec 001), con `actorId` nulo en el cierre automático.
- Consume: ninguno nuevo. El listener de la spec 003 ya avisa al ciudadano.

## Datos (ADR-0005)

Migración nueva `V202610301600__lifecycle_allow_system_actor.sql`: `status_changes.actor_id` pasa a admitir `null`. No se edita la migración ya integrada. En la entidad `StatusChange`, `actorId` deja de llevar `@Column(nullable = false)`, para que `ddl-auto: validate` coincida. El índice `status_changes_incident_created_idx (incident_id, created_at desc, id desc)` ya existe y sirve para localizar el último cambio de cada incidencia; si la consulta de candidatas necesita otro, el plan lo decide mirando las consultas.

## Impacto en otros módulos

- **P2 (`incidents`):** ninguno. El cierre usa `IncidentService.changeStatus` tal como está (`RESOLVED → CLOSED`). Se confirma en el plan que no depende del usuario actual.
- **P1 (`identity`):** ninguno. Si la auditoría de los cambios de estado se publica con `AuditableAction`, el actor nulo es válido ("acción del sistema", spec `identity/008`).
- **lifecycle (spec 003):** el listener de notificaciones ya tolera `actorId` nulo: compara el actor con el dueño de la incidencia con `Objects.equals` (#107). Un test lo deja fijado.

## Supuestos

1. `[CONFIRMADO]` La spec `lifecycle/001` permite `RESOLVED → CLOSED` con `:close` del operador.
2. `[CONFIRMADO]` `AuditableAction` admite un actor nulo para acciones del sistema.
3. `[INFERIDO]` Siete días es un plazo razonable para que el ciudadano reabra.
4. `[INFERIDO]` Con una sola instancia de la aplicación, la tarea corre una vez al día.

## Deuda técnica que introduce esta spec

Registrada en `docs/specs/lifecycle/deuda-tecnica.md` como D-L15 y D-L16. La D-L16 la cierra la spec [`lifecycle/017`](../017-plazo-de-cierre-por-categoria/spec.md) (#330): plazo por categoría y aviso previo.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-L15 | El planificador de Spring tiene un hilo único, compartido con otras tareas (por ejemplo, el importador de `urbancontext`); y con varias instancias la tarea correría dos veces (lo cubre el 409) | Haya más de una instancia o más tareas programadas | Un planificador con su propio pool o un bloqueo entre instancias |
| D-L16 | Plazo único para todas las incidencias y sin aviso al ciudadano antes del cierre | El personal pida plazos por categoría o aviso previo | Plazo configurable por categoría y un aviso antes del cierre |

> Actualizada por la spec 008 (D-L15): el planificador tiene ahora 2 hilos (`spring.task.scheduling.pool.size`), así que el importador de `urbancontext` no retrasa el cierre. Con varias instancias, la tarea sigue corriendo en cada una, sin efecto duplicado (lo cubre el 409).

## Preguntas abiertas

Ninguna.
