---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12]              # como soporte: las transiciones las dispara lifecycle (P3)
autor: Fernan
fecha: 2026-10-24
---

# 002 · API de cambio de estado para lifecycle

Issue: #18

> **Nota (2026-12-28):** la spec [`lifecycle/027`](../../lifecycle/027-rechazar-devolver-y-cerrar/spec.md) añade una transición a la tabla y al criterio 1: `ASSIGNED → REJECTED`.

## Objetivo

Dar a `lifecycle` (P3) una operación pública para cambiar el estado de una incidencia respetando las transiciones permitidas. El campo `status` es de `Incident` (P2) y ADR-0003 prohíbe que otro módulo use su entidad o su repositorio, así que el cambio tiene que pasar por la fachada `IncidentService`.

## Alcance

- Incluye:
  - Tabla de transiciones en `IncidentStatus`, con el contenido que fija la spec `lifecycle/001-cambios-de-estado` (aprobada).
  - Método de dominio en `Incident` que cambia el estado, comprueba la transición y actualiza `updatedAt`.
  - `IncidentService.changeStatus(Long incidentId, IncidentStatus target)`, que devuelve el estado anterior y la incidencia actualizada.
  - `InvalidStatusTransitionException` con `code = INVALID_STATUS_TRANSITION`.
  - Corregir el apartado "Impacto en otros módulos" de `lifecycle/001`, que dice que P2 no se ve afectado.
- Fuera de alcance:
  - Roles y permisos de cada transición: los comprueba `lifecycle` (y depende de P1).
  - Endpoints de acción (`POST /api/v1/incidents/{id}:validate`, `:reject`…), `StatusChange` y el evento de cambio de estado: son de `lifecycle`.
  - "Solicitar información" (`REPORTED → REPORTED`): no cambia el estado, así que `lifecycle` no llama a `changeStatus` (spec `lifecycle/001`, decisión 2).
  - Acceso al `reporterId` para la regla "CITIZEN solo el suyo": el campo llega con la spec 003; esta spec no añade nada para él.
  - Bloqueo optimista (`@Version`): ver "Preguntas abiertas".

## Transiciones (copiadas de `lifecycle/001`)

| Desde | Hacia |
|---|---|
| `REPORTED` | `VALIDATED`, `REJECTED` |
| `VALIDATED` | `REJECTED`, `ASSIGNED` |
| `ASSIGNED` | `IN_PROGRESS` |
| `IN_PROGRESS` | `RESOLVED` |
| `RESOLVED` | `CLOSED`, `REOPENED` |
| `REOPENED` | `ASSIGNED` |
| `REJECTED`, `CLOSED` | ninguno (estados finales) |

Cualquier otra combinación, incluido pasar al mismo estado en el que ya está, es una transición no permitida. Son 9 transiciones permitidas de 8 × 8 = 64 combinaciones posibles; las otras 55 se rechazan.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Para cada una de las 64 combinaciones (estado actual, estado destino), `IncidentStatus.canTransitionTo` devuelve `true` exactamente en las 9 de la tabla y `false` en las otras 55.
2. Dada una incidencia en `REPORTED`, cuando se cambia a `VALIDATED`, entonces su estado es `VALIDATED`, su `updatedAt` es posterior o igual al anterior y su `createdAt` no cambia.
3. Dada una incidencia en `RESOLVED`, cuando se intenta cambiar a `IN_PROGRESS`, entonces se lanza `InvalidStatusTransitionException` con `code = INVALID_STATUS_TRANSITION`, y el estado y el `updatedAt` no cambian.
4. Dada una incidencia en `CLOSED` o `REJECTED`, cuando se intenta cambiar a cualquier estado, entonces se lanza `InvalidStatusTransitionException`.
5. Dado un id que no existe, cuando se llama a `IncidentService.changeStatus`, entonces se lanza `IncidentNotFoundException`.
6. Dada una incidencia guardada en `REPORTED`, cuando se llama a `IncidentService.changeStatus(id, VALIDATED)`, entonces devuelve `fromStatus = REPORTED` y una `IncidentResponse` con `status = VALIDATED`, y al leerla de nuevo (`findById`) el estado persistido es `VALIDATED` (test de integración con PostgreSQL).
7. Dada una transición no permitida, cuando se llama a `IncidentService.changeStatus`, entonces no se persiste ningún cambio (test de integración).
8. La entidad sigue sin ofrecer ningún método público que asigne el estado sin comprobar la transición.

## Contrato (ADR-0003)

No hay endpoints nuevos: es API Java entre módulos, en el paquete raíz de `incidents`.

```java
// incidents (paquete raíz)
public enum IncidentStatus {
    REPORTED, VALIDATED, REJECTED, ASSIGNED, IN_PROGRESS, RESOLVED, REOPENED, CLOSED;

    public boolean canTransitionTo(IncidentStatus target) { … }
}

public record IncidentStatusTransition(IncidentStatus fromStatus, IncidentResponse incident) {}

public class IncidentService {
    /**
     * Cambia el estado si la transición está permitida.
     * @throws IncidentNotFoundException si no existe la incidencia
     * @throws InvalidStatusTransitionException si la transición no está permitida
     */
    @Transactional
    public IncidentStatusTransition changeStatus(Long incidentId, IncidentStatus target) { … }
}

public class InvalidStatusTransitionException extends RuntimeException {
    public String code() { return "INVALID_STATUS_TRANSITION"; }
}
```

- `IncidentStatusTransition` devuelve también el estado anterior porque `lifecycle` lo necesita para guardar el `StatusChange` y publicar su evento. Así no tiene que leer la incidencia dos veces.
- Uso esperado desde `lifecycle`: su servicio llama a `changeStatus` dentro de su propia transacción, guarda el `StatusChange` con `fromStatus` y `target`, y devuelve `incident` al cliente.
- Cuando `lifecycle` exponga sus endpoints, `InvalidStatusTransitionException` se traducirá a **409** `INVALID_STATUS_TRANSITION` (ADR-0008). Hasta que exista el manejador de P1, la excepción lleva un `@ResponseStatus(CONFLICT)` provisional, igual que `IncidentNotFoundException`.

**Endpoints para el frontend:** ninguno de P2. El frontend usará los de `lifecycle`.

## Eventos (ADR-0004)

- Publica: ninguno. El evento de cambio de estado lo publica `lifecycle`.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios en la tabla `incidents`.

## Impacto en otros módulos

- **P3 (lifecycle):** usa `IncidentService.changeStatus`, `IncidentStatusTransition` e `InvalidStatusTransitionException`. Este PR corrige el apartado "Impacto en otros módulos" de `docs/specs/lifecycle/001-cambios-de-estado/spec.md` para reflejarlo. Revisa: el dueño de P3.
- **P1, P4, P5, frontend:** ninguno.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[INFERIDO]` La tabla de transiciones es la de `lifecycle/001` (aprobación pendiente de fusionar en el PR #23; la tabla no cambia).
2. `[INFERIDO]` La tabla vive en el enum `IncidentStatus` (paquete raíz) porque las transiciones son una propiedad del estado y así P3 puede consultarla sin duplicarla.
3. `[INFERIDO]` Pasar al mismo estado (`target == estado actual`) se rechaza. "Solicitar información" no llama a `changeStatus` (decisión 2 de `lifecycle/001`).
4. `[INFERIDO]` `updatedAt` se fija en el método de dominio con el instante que recibe del servicio, truncado a microsegundos como en la spec 001 (ya no hay `@PreUpdate`).
5. `[CONFIRMADO]` Sin bloqueo optimista: si dos operadores cambian la misma incidencia a la vez, gana el último. Es suficiente para la v1.

## Preguntas abiertas

Ninguna bloquea el plan.

| # | Pregunta | Estado | Dónde se sigue |
|---|---|---|---|
| 1 | Nombre del evento de cambio de estado: `IncidentStatusChangedEvent` (spec `lifecycle/001`) frente a `IncidentStatusChanged` (ADR-0004, nombre en pasado y sin sufijo) | Es de P3; no afecta a esta spec | Se señala en "Notas para quien revise" del PR, para el dueño de P3 |
| 2 | ¿Hace falta bloqueo optimista (`@Version`)? | Resuelta: no en la v1, gana el último cambio (supuesto 5) | — |
| 3 | `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED` las dispara `Assignment` (RF11), aún sin spec | Resuelta: esta spec ya las permite y P3 decide cuándo se usan | Spec de `Assignment` (P3) |
