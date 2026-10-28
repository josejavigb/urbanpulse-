---
estado: borrador        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11]
autor: Jose Javier
fecha: 2026-10-28
---

# 002 · Asignación de una incidencia a un departamento

Issue: #30

## Objetivo

Que el operador asigne una incidencia validada a un departamento, y la reasigne si hace falta, dejando constancia de quién lo hizo, cuándo y por qué (RF11). El técnico que acepta el trabajo queda guardado en la asignación, y solo él puede resolverla.

Esta spec añade al módulo `lifecycle`:

- la acción `:assign` del `OPERATOR`, con departamento y motivo obligatorios;
- la entidad `Assignment`, temporal: una incidencia tiene varias a lo largo del tiempo y solo una activa;
- el técnico responsable: `:start` lo guarda en la asignación activa y `:resolve` solo lo permite a él.

## Alcance

- Incluye:
  - `POST /api/v1/incidents/{id}:assign` para `VALIDATED → ASSIGNED`, `REOPENED → ASSIGNED` y la reasignación `ASSIGNED → ASSIGNED`.
  - La entidad `Assignment` y su tabla `assignments` (migración Flyway nueva).
  - Los cambios en `:start` y `:resolve` de la spec 001: guardar al técnico y permitir resolver solo a ese técnico.
- Fuera de alcance:
  - Reasignar una incidencia en `IN_PROGRESS`: límite de la v1 (deuda D-L7).
  - Equipos (deuda D-L4) y departamento de los técnicos (deuda D-L5).
  - Asignar por defecto según la categoría (`departmentOf`): la categoría de la incidencia sigue en texto libre (D-04 de `incidents`). El operador indica siempre el departamento.
  - Un evento de asignación: no tiene consumidor (ver "Eventos"). Avisar de la asignación es de la spec 003 (#32).
  - Acciones del sistema: la asignación es siempre manual.
  - La cola de trabajo del personal: ver "Preguntas abiertas".

## Decisiones de diseño

1. **Asignación manual del operador.** El enunciado dice que el operador "valida, rechaza, clasifica, prioriza y asigna". `:assign` solo lo puede hacer el `OPERATOR`; el resto de roles, incluido `ADMIN`, recibe 403 `FORBIDDEN`.
2. **Departamento y motivo obligatorios.** `departmentId` y `reason` (hasta 2000 caracteres, como el resto de motivos) van siempre en el cuerpo. El departamento se comprueba con `CatalogService.departmentExists`: si no existe o está inactivo, 422 `INVALID_DEPARTMENT`, el mismo `code` que usa `identity` para un departamento no válido (spec `identity/006`, criterio 10).
3. **La tabla de transiciones no se repite.** `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED` pasan por `IncidentService.changeStatus`, que decide el 404 y el 409. La reasignación en `ASSIGNED` no pasa por `changeStatus`, que rechaza el mismo estado, igual que "solicitar información" (spec 001, decisión 2 y plan, decisión 4): ver la decisión 9.
4. **Una sola asignación activa por incidencia.** Crear una asignación cierra la que estaba activa (`ended_at`). No se cierra al resolver, al cerrar ni al reabrir: la última asignación sigue indicando qué departamento llevó la incidencia. Al reabrir, el operador vuelve a asignar y la nueva asignación empieza sin técnico.
5. **Cada asignación deja su `StatusChange`.** `VALIDATED → ASSIGNED`, `REOPENED → ASSIGNED` o `ASSIGNED → ASSIGNED`, con el operador como actor (`actor_id` obligatorio) y el motivo en `reason`. El motivo vive en `StatusChange`, no en `Assignment`.
6. **El técnico que acepta queda guardado.** `:start` (`ASSIGNED → IN_PROGRESS`) lo puede hacer cualquier `TECHNICIAN`, como en la spec 001, y guarda al usuario actual como técnico de la asignación activa. Desde esta spec, `:resolve` solo lo permite a ese técnico: otro `TECHNICIAN` recibe 403 `FORBIDDEN`. Sustituye el "hasta entonces, `:resolve` admite cualquier `TECHNICIAN`" de la spec 001 (decisión 5).
7. **Reasignar al mismo departamento se permite.** Deja constancia del motivo, igual que cualquier otra reasignación.
8. **Orden de las comprobaciones de `:assign`.** Un cuerpo no válido da 422 `VALIDATION_ERROR` antes que el 401 o el 403, como en el resto de la API (spec `identity/005`). Después, en el servicio: el rol (401, 403), el departamento (422 `INVALID_DEPARTMENT`), la incidencia (404) y el estado (409).
9. **Cómo distingue `:assign` una reasignación.** `ASSIGNED → ASSIGNED` no pasa por `IncidentService.changeStatus`, y `canTransitionTo` no lo permite. Por eso `lifecycle` lee el estado actual con `IncidentService.findById`:
   - si está en `ASSIGNED`, es una reasignación: guarda el `StatusChange` `ASSIGNED → ASSIGNED`, cierra la asignación activa y crea la nueva, sin llamar a `changeStatus` y sin publicar ningún evento;
   - en cualquier otro estado, llama a `changeStatus(ASSIGNED)`, que valida la transición (409 `INVALID_STATUS_TRANSITION` si no procede).

   Es el único sitio donde `lifecycle` mira el estado de la incidencia. El orden de errores de la decisión 8 se mantiene.

Notas para el plan:

- Dos operadores que asignan la misma incidencia a la vez chocan con el índice único parcial de `assignments`: el choque debe responder 409 con su propio `code`, no 500.
- Hibernate ejecuta los `INSERT` antes que los `UPDATE` en un mismo flush: cerrar la asignación vieja y crear la nueva exige un `flush` explícito entre las dos operaciones.

## Transiciones de `:assign`

| Desde | Hacia | Rol | Cuerpo obligatorio | Pasa por `changeStatus` | Qué se guarda |
|---|---|---|---|---|---|
| VALIDATED | ASSIGNED | OPERATOR | `departmentId` y `reason` | Sí | `Assignment` nueva (sin técnico) y `StatusChange` |
| REOPENED | ASSIGNED | OPERATOR | `departmentId` y `reason` | Sí | Cierra la activa, `Assignment` nueva (sin técnico) y `StatusChange` |
| ASSIGNED | ASSIGNED | OPERATOR | `departmentId` y `reason` | No | Cierra la activa, `Assignment` nueva (sin técnico) y `StatusChange` |

Desde cualquier otro estado, incluido `IN_PROGRESS` (D-L7), `:assign` responde **409** `INVALID_STATUS_TRANSITION`.

Cambios en dos acciones de la spec 001:

| Acción | Transición | Rol | Qué cambia |
|---|---|---|---|
| `:start` | ASSIGNED → IN_PROGRESS | Cualquier TECHNICIAN | Guarda al usuario actual como técnico de la asignación activa |
| `:resolve` | IN_PROGRESS → RESOLVED | El TECHNICIAN de la asignación activa | Otro `TECHNICIAN` recibe 403 `FORBIDDEN` |

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

### Asignar y reasignar

1. Dado una incidencia en `VALIDATED`, cuando un `OPERATOR` la asigna a un departamento activo con motivo, entonces pasa a `ASSIGNED`, se crea una `Assignment` activa con ese departamento, sin técnico y con el operador como `assignedBy`, y un `StatusChange` `VALIDATED → ASSIGNED` con el motivo.
2. Dado una incidencia en `REOPENED`, cuando un `OPERATOR` la asigna con motivo, entonces pasa a `ASSIGNED`, la asignación anterior queda cerrada (`endedAt`) y se crea otra activa sin técnico.
3. Dado una incidencia en `ASSIGNED`, cuando un `OPERATOR` la reasigna con motivo, entonces sigue en `ASSIGNED`, la asignación anterior queda cerrada, se crea otra activa y se guarda un `StatusChange` `ASSIGNED → ASSIGNED` con el motivo, sin llamar a `changeStatus`.
4. Dado cualquier asignación, cuando se crea, entonces la incidencia tiene exactamente una asignación activa.

### Errores

5. Dado un `departmentId` que no existe o un departamento inactivo, cuando un `OPERATOR` asigna, entonces responde **422** `INVALID_DEPARTMENT` y no cambia nada.
6. Dado una petición sin `departmentId`, sin motivo, con un motivo en blanco o de más de 2000 caracteres, cuando se envía, entonces responde **422** `VALIDATION_ERROR` y no cambia nada.
7. Dado una incidencia en `REPORTED`, `IN_PROGRESS`, `RESOLVED`, `REJECTED` o `CLOSED`, cuando un `OPERATOR` la asigna, entonces responde **409** `INVALID_STATUS_TRANSITION` y no cambia nada.
8. Dado una incidencia que no existe, cuando un `OPERATOR` la asigna a un departamento activo, entonces responde **404** `INCIDENT_NOT_FOUND`.
9. Dado un usuario sin sesión, cuando asigna, entonces responde 401. Dado un `CITIZEN`, un `TECHNICIAN` o un `ADMIN`, responde 403 `FORBIDDEN`. En los dos casos nada cambia.

### Técnico responsable

10. Dado una incidencia en `ASSIGNED`, cuando un `TECHNICIAN` hace `:start`, entonces pasa a `IN_PROGRESS` y su id queda como técnico de la asignación activa.
11. Dado una incidencia en `IN_PROGRESS` aceptada por un técnico, cuando otro `TECHNICIAN` hace `:resolve`, entonces responde **403** `FORBIDDEN` y no cambia nada. Cuando lo hace el técnico que la aceptó, con nota de resolución, pasa a `RESOLVED`.

### Historial y evento

12. Dado una incidencia asignada y reasignada, cuando se consulta su historial (`GET /api/v1/incidents/{id}/status-changes`, spec 001), entonces aparece un `StatusChange` por cada asignación, con su motivo y su actor, y ninguna `Assignment` se borra.
13. Dado una asignación desde `VALIDATED` o `REOPENED`, cuando se confirma, entonces se publica `IncidentStatusChanged`. Dado una reasignación en `ASSIGNED`, no se publica ningún evento, porque el estado no cambia.
14. Dado que falla el guardado de la `Assignment` o del `StatusChange`, cuando ocurre, entonces la incidencia no cambia de estado y la asignación anterior sigue activa.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:assign` | OPERATOR | `AssignRequest` | 200 `IncidentResponse` | 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`, 422 `VALIDATION_ERROR` o `INVALID_DEPARTMENT` |

`:start` y `:resolve` mantienen el contrato de la spec 001. `:resolve` puede responder además 403 `FORBIDDEN` a un `TECHNICIAN` que no es el de la asignación activa.

```java
record AssignRequest(Long departmentId, String reason) {}   // los dos obligatorios; reason hasta 2000 caracteres
```

## Eventos (ADR-0004)

- Publica: ningún evento propio. `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED` ya publican `IncidentStatusChanged` (spec 001). La reasignación (`ASSIGNED → ASSIGNED`) no publica nada, porque el estado no cambia. Un evento de asignación se añadirá cuando haya un consumidor.
- Consume: ninguno.

## Datos (ADR-0005)

Tabla nueva `assignments`, en una migración nueva de `lifecycle`, `V<yyyyMMddHHmm>__lifecycle_create_assignments.sql`:

- `id`.
- `incident_id`, `department_id`, `technician_id` y `assigned_by`: sin FK, porque son de otros módulos (ADR-0003). `technician_id` es nullable: vacío hasta que un técnico acepta.
- `started_at`, obligatorio.
- `ended_at`, nullable: vacío mientras la asignación está activa.

Índice único parcial `(incident_id) where ended_at is null`: una sola asignación activa por incidencia (decisión 4). Las filas no se borran.

"Activa" significa "no sustituida": una asignación solo se cierra al crear otra, así que las de incidencias ya `CLOSED` o `REJECTED` siguen con `ended_at` nulo.

## Impacto en otros módulos

- **P1 (identity):** `CatalogService.departmentExists` comprueba el departamento. Es real desde la #94 (spec `identity/006`, ya en `develop`): `true` solo si el departamento existe y está activo. El rol se exige con `requireAnyRole` y el actor sale de `currentUserId()`, como en la spec 001.
- **P2 (incidents):** ninguno. `IncidentStatus.canTransitionTo` ya permite `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED`, y no cambia: la reasignación no pasa por `changeStatus`.
- **lifecycle (spec 001, #27):** `StatusChangeService.start` y `resolve` cambian según la decisión 6. `LifecycleAction` gana el valor `ASSIGN` (`OPERATOR`, motivo obligatorio).
- **P4 (search):** ninguno en esta spec. El departamento de una incidencia vive en su asignación activa; el filtro por departamento de RF07 se trata en "Preguntas abiertas".

## Deuda

Sin entradas nuevas. Siguen vigentes, en `docs/specs/lifecycle/deuda-tecnica.md`: D-L4 (sin equipos), D-L5 (técnicos sin departamento) y D-L7 (sin reasignar en `IN_PROGRESS`).

## Supuestos

- `[CONFIRMADO]` `CatalogService.departmentOf` y `departmentExists` son reales desde la #94, fusionada en `develop` (`e1e4ec9`).
- `[CONFIRMADO]` `IncidentStatus.canTransitionTo` permite `VALIDATED → ASSIGNED` y `REOPENED → ASSIGNED`, y rechaza `ASSIGNED → ASSIGNED` e `IN_PROGRESS → ASSIGNED`.
- `[CONFIRMADO]` Hoy ninguna incidencia está en `ASSIGNED`: sin `:assign`, no se puede llegar a ese estado. Toda incidencia en `ASSIGNED` o en `IN_PROGRESS` tendrá una asignación activa.
- `[INFERIDO]` El build de la spec 001 (#27) estará terminado cuando se construya esta spec, porque `:start` y `:resolve` cambian sobre `StatusChangeService`.

## Preguntas abiertas

- `[ABIERTA]` **La cola de trabajo.** Los técnicos necesitan ver qué incidencias pueden aceptar, y el operador las `VALIDATED` pendientes de asignar. Hoy el personal no tiene ningún endpoint para verlas. Hechos:
  1. Solo se reasigna desde `ASSIGNED`, y el técnico se guarda en `:start`, que pasa a `IN_PROGRESS`. Así que toda incidencia en `ASSIGNED` está sin técnico: la cola del técnico es "las incidencias en `ASSIGNED`" y un parámetro `unassigned` sobra.
  2. Un `GET` en `lifecycle` devolvería asignaciones, no incidencias: el técnico no vería el título ni la ubicación sin pedir cada incidencia a `incidents`. Tampoco cubre la cola del operador (`VALIDATED`), que no tiene asignación.
  3. La spec `incidents/004` reserva el listado general del personal a RF07 (P4): "Listado general con filtros para el personal: es RF07, de P4".
  4. Hoy el personal recibe 404 en `GET /api/v1/incidents/{id}` (D-10 de `incidents`, abierta): `IncidentController.findById` llama a `IncidentService.findForCurrentUser`, que solo deja ver las incidencias del usuario actual. Un listado del personal necesita también abrir el detalle, y eso es de `incidents`.

  Opciones:
  - (a) Un `GET` en `lifecycle` con las asignaciones activas, paginado por cursor.
  - (b) Un listado por estado en `search` (RF07, P4). Solo necesita P4 → P2, que ya está permitido. Filtrar por departamento exigiría P4 → P3 y queda para la v0.2.
  - (c) Que `incidents` abra al personal el listado `reporter=me` con un filtro por `status`.

  Recomendación: (b), con (c) como plan B si no llega a tiempo. `lifecycle` no expone cola. Lo decide José Javier antes de pedir la aprobación de esta spec.
