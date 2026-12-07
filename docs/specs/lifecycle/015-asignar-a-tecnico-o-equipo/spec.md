---
estado: borrador        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11, RF14]        # deuda D-L4
autor: Jose Javier
fecha: 2026-12-07
---

# 015 · Asignar a un técnico o a un equipo del departamento

Issue: #301

## Objetivo

El RF11 pide asignar una incidencia a un "departamento, equipo o técnico". Hoy solo se asigna a un departamento: el técnico queda registrado cuando alguno del departamento la acepta con `:start` (spec 010) y no hay equipos (deuda D-L4).

Esta spec permite al operador elegir además, al asignar, **un técnico** o **un equipo** de ese departamento. Si lo elige, solo esa persona (o los miembros del equipo) recibe el aviso y puede empezarla. Si no elige ninguno, todo funciona como ahora.

La parte del técnico se puede hacer ya con lo que da `identity`. La de los equipos depende de que `identity` tenga equipos, que hoy no existen (ver "Preguntas abiertas"): queda escrita como alcance, pero no pasa a plan hasta que se resuelva Q-2.

## Alcance

- Incluye, **parte A (técnico)**:
  - `:assign` acepta un `technicianId` opcional, que tiene que pertenecer al departamento elegido (si no, 422).
  - Se guarda en la asignación, en una columna nueva de `assignments` (`designated_technician_id`), con una migración nueva.
  - `:start`: con técnico designado, solo él puede empezarla; los demás, 403. Sin técnico designado, como ahora (cualquier técnico del departamento, spec 010).
  - Reasignar (`:assign` sobre `ASSIGNED`) cambia o quita el técnico, igual que cambia el departamento.
  - `IncidentAssigned` lleva el técnico designado (nulo si no hay), y el aviso va solo a él.
  - Auditoría de `INCIDENT_ASSIGNED` con el técnico.
  - Contrato: `AssignRequest`, `AssignmentResponse`, el error nuevo y la instantánea `docs/api/openapi.json`.
  - Frontend: el operador elige técnico al asignar (`AssignForm`) y el botón "Empezar" solo se muestra al técnico designado (`StaffActionPanel`).
- Incluye, **parte B (equipos)**, pendiente de Q-2: lo mismo con un `teamId` opcional (ver "Parte B: equipos").
- Fuera de alcance:
  - Crear, editar o dar de baja equipos, y sus miembros: es de `identity`.
  - Cambiar quién **ve** la incidencia: el ámbito del personal sigue siendo el departamento (spec 010, `incidents/011` en la PR #293 y ADR-0019). Designar un técnico solo limita quién la empieza y a quién se avisa.
  - La cola o el filtro "asignadas a mí" en la bandeja o el panel (`search`).
  - Reasignar una incidencia en curso (D-L7).
  - Índices nuevos: ninguno, salvo que una medición con la carga por SQL (`EXPLAIN ANALYZE`) los justifique (#301). Ninguna consulta nueva filtra por la columna nueva.
  - `scripts/demo-data` y `scripts/volume-data`: no cambian. Asignan sin técnico, que sigue siendo válido.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Asignar con técnico**

1. Dado un operador y un técnico T del departamento A, cuando asigna una incidencia en `VALIDATED` a A con `technicianId` = T, entonces responde 200, la asignación activa guarda A y T como técnico designado, `technicianId` (quien la acepta) sigue nulo, y el historial (`GET /incidents/{id}/assignments`) lo devuelve en `designatedTechnicianId`.
2. Dado un operador que asigna sin `technicianId`, entonces responde 200 y la asignación no tiene técnico designado: todo funciona como en la spec 010.
3. Dado un `technicianId` que no pertenece a A (es de otro departamento, no es técnico, no existe o A no está entre sus departamentos activos), cuando asigna a A, entonces responde 422 `INVALID_TECHNICIAN` y no cambia nada: ni estado, ni asignación, ni `StatusChange`, ni eventos, ni auditoría.
4. Dado el orden de los errores de `:assign`, entonces es: rol (401, 403), cuerpo (422 `VALIDATION_ERROR`), departamento (422 `INVALID_DEPARTMENT`), técnico (422 `INVALID_TECHNICIAN`), incidencia (404) y estado (409). El técnico se comprueba después del departamento y antes de leer la incidencia, como el departamento en la spec 002 (decisión 8).
5. Dado que la consulta de los departamentos del técnico falla (`UserDirectory.departmentIdsOf` lanza), cuando asigna con `technicianId`, entonces responde 500 `INTERNAL_ERROR` y no cambia nada. Un fallo nunca se trata como "pertenece" ni como "no pertenece".

**Reasignar**

6. Dado una incidencia en `ASSIGNED` con el técnico designado T1 en A, cuando el operador la reasigna a A con T2, entonces se cierra la asignación anterior y la activa tiene T2; si la reasigna sin `technicianId`, la activa no tiene técnico designado; si la reasigna a B con T3 de B, la activa tiene B y T3. Como hoy, se guarda un `StatusChange` `ASSIGNED -> ASSIGNED` y no se publica `IncidentStatusChanged`.
7. Dado una incidencia en `REOPENED`, cuando se asigna con técnico, entonces se comporta como el criterio 1.

**Empezar**

8. Dado una incidencia en `ASSIGNED` con técnico designado T en A, cuando T llama a `:start`, entonces responde 200, pasa a `IN_PROGRESS` y T queda como `technicianId` de la asignación activa.
9. Dado esa misma incidencia, cuando otro técnico de A llama a `:start`, entonces responde 403 `FORBIDDEN` y no cambia nada.
10. Dado una incidencia con técnico designado T y T ya no pertenece a A (lo quitaron del departamento o A se dio de baja), cuando T llama a `:start`, entonces responde 403 `FORBIDDEN`: se exige el departamento (spec 010) **y** ser el designado. La incidencia sigue en `ASSIGNED` hasta que el operador la reasigna.
11. Dado una incidencia sin técnico designado, cuando un técnico de A llama a `:start`, entonces responde 200, como en la spec 010.
12. Dado el orden de los errores de `:start`, entonces sigue siendo el de la spec 010 (criterio 6): rol, 404, 409 y, por último, 403 si no es del departamento o no es el designado.

**Evento y avisos**

13. Dado una asignación con técnico T, cuando se confirma, entonces se publica `IncidentAssigned` con `designatedTechnicianId` = T; sin técnico, con `designatedTechnicianId` nulo. Lo demás del evento no cambia (spec 010, criterios 9 a 11).
14. Dado `IncidentAssigned` con técnico T, cuando se procesa, entonces solo T recibe un aviso ("Se te ha asignado la incidencia: «<título>»"), con correo si lo tiene activado, y ningún otro técnico del departamento. No se consulta `technicianIdsIn`.
15. Dado `IncidentAssigned` sin técnico, entonces se avisa a todos los técnicos del departamento, como en la spec 010.
16. Dado el mismo evento entregado dos veces, entonces T no recibe un segundo aviso ni un segundo correo. La clave de idempotencia es la misma de la spec 010 (`IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`), única por destinatario.
17. Dado una reasignación de T1 a T2, entonces solo se avisa a T2 (decisión P-3 de la spec 010: al anterior no se le avisa).

**Auditoría**

18. Dado una asignación con técnico T, entonces la entrada `INCIDENT_ASSIGNED` incluye "Técnico: T" en el detalle, después del departamento. Sin técnico, el detalle no cambia.

**Frontend (Vitest, Testing Library y MSW)**

19. Dado un operador en el formulario de asignar, cuando elige un departamento, entonces se cargan los técnicos de ese departamento (fuente pendiente de Q-1) y aparece un campo "Técnico (opcional)" con la opción por defecto "Cualquiera del departamento". Al cambiar de departamento, el técnico elegido se borra.
20. Dado que el operador elige un técnico y envía, entonces la petición `:assign` lleva `technicianId`; si deja "Cualquiera del departamento", no lo lleva.
21. Dado que la API responde 422 `INVALID_TECHNICIAN`, entonces se muestra el error en el campo del técnico y el formulario sigue abierto.
22. Dado que falla la carga de los técnicos, entonces se avisa en el campo, se puede asignar solo al departamento y la pantalla no se rompe.
23. Dado un técnico que ve una incidencia en `ASSIGNED` cuya asignación activa tiene otro técnico designado, entonces no ve "Empezar", aunque sea del departamento. Si el designado es él (`designatedTechnicianId` = su id en `GET /users/me`) y es del departamento, lo ve. Sin técnico designado, se aplica la regla de la spec 010 (criterios 19 a 22).

**General**

24. Tests unitarios (`AssignmentService`, `StatusChangeService`, `NotificationListener`, `LifecycleAudit`, con `UserDirectory` simulado), web (`:assign` con 401, 403, 422 `VALIDATION_ERROR`, 422 `INVALID_TECHNICIAN` y ProblemDetail; `:start` con 403) e integración con Testcontainers (`postgres:16`): asignar con técnico → aviso solo a él → `:start` de otro técnico del departamento (403) y del designado (200); y reasignar quitando el técnico → aviso al departamento → `:start` de cualquiera del departamento. Después, la migración pasa con `ddl-auto: validate`, y `ModularityTests`, `OpenApiContractTest` y `./mvnw -B verify` pasan enteros; en el frontend, `npm run lint`, `npm run build` y `npm test`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:assign` | OPERATOR | `AssignRequest` | 200 `IncidentResponse` | 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`, `INCIDENT_LOCKED` o el conflicto de asignación, 422 `VALIDATION_ERROR`, `INVALID_DEPARTMENT` o **`INVALID_TECHNICIAN` (nuevo)** |
| POST | `/api/v1/incidents/{id}:start` | TECHNICIAN | — | 200 `IncidentResponse` | Sin cambios: 403 `FORBIDDEN` también si no es el técnico designado |
| GET | `/api/v1/incidents/{id}/assignments` | OPERATOR, TECHNICIAN, ADMIN | — | 200 `CursorPage<AssignmentResponse>` | Sin cambios |

```java
// web (interno): technicianId opcional; teamId llega con la parte B
record AssignRequest(@NotNull Long departmentId, Long technicianId,
                     @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {}

// API pública de lifecycle: campo nuevo al final; technicianId sigue siendo quien la acepta con :start
record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                          Instant startedAt, Instant endedAt, Long designatedTechnicianId) {}
```

- Error nuevo `InvalidTechnicianException` en el paquete raíz de `lifecycle`, que extiende `shared.DomainException`: 422, `code` `INVALID_TECHNICIAN`, "El técnico no pertenece al departamento elegido".
- Cambios compatibles: el campo de la petición es opcional y el de la respuesta, nuevo. Se regenera `docs/api/openapi.json` (spec `identity/007`) y los tipos del frontend.

## Eventos (ADR-0004)

- Publica, cambiado (API pública de `lifecycle`):

  ```java
  /** ... designatedTechnicianId: el técnico que eligió el operador, o nulo si la asignación es a todo el departamento (spec 015). */
  public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt, Long designatedTechnicianId) {}
  ```

- **Por qué lleva el técnico:** el aviso tiene que salir solo de los campos del evento, para ser idempotente y no depender de lo que haya en la tabla cuando se procese (una reasignación posterior). Leer la asignación en el listener sería otra consulta y otro método del repositorio para lo mismo.
- **Por qué no afecta a `search` (ADR-0019):** `search` todavía no consume `IncidentAssigned` (ningún código de `search` lo usa en `develop` ni en las ramas abiertas). Cuando lo haga, para `incident_facts` solo necesita el departamento (DD-006, 7.2), y el campo nuevo, nulo o no, lo puede ignorar. El ámbito del técnico en el panel sigue saliendo de `departmentIdsOf` e `incidentIdsAssignedTo` (ADR-0019, DD-006 7.5): designar un técnico no cambia quién ve la incidencia, así que el ADR-0019 no cambia. Si algún día `search` quiere un filtro "asignadas a mí", necesitará un ADR nuevo (Q-3).
- Publica, sin cambios: `IncidentStatusChanged` (solo si cambia el estado) y `AuditableAction` `INCIDENT_ASSIGNED` (con el técnico en el detalle) e `INCIDENT_STARTED`.
- Consume, cambiado: `IncidentAssigned` en `NotificationListener`, con los destinatarios de los criterios 14 y 15. Mensaje nuevo en `NotificationMessages`.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__lifecycle_add_assignment_designated_technician.sql` (con un instante posterior a las migraciones de las PR abiertas de `lifecycle`; se comprueba al escribir el plan):

```sql
alter table assignments add column designated_technician_id bigint;
```

- Nula: las asignaciones existentes y las que se hacen sin técnico. Sin clave ajena (ADR-0003): es un id de `identity`, como `technician_id`.
- Sin índice: `:start` lee la asignación activa por el índice único que ya existe, y nada filtra por esta columna.
- Columna aparte, no `technician_id`: `technician_id` es "quien la aceptó" y el contrato y el historial lo documentan así ("nulo hasta que un técnico acepta", spec 002). Reutilizarla mezclaría "a quién se encargó" con "quién la empezó", y el historial no podría distinguir una incidencia encargada de una ya aceptada.

## Parte B: equipos

Pendiente de Q-2. Lo que haría `lifecycle` con la fachada que se propone allí:

- `:assign` acepta un `teamId` opcional, excluyente con `technicianId` (los dos a la vez: 422 `VALIDATION_ERROR`). Si el equipo no existe, no está activo o no es del departamento elegido: 422 `INVALID_TEAM`, en el mismo punto del orden que `INVALID_TECHNICIAN`.
- Se guarda en una columna nueva `designated_team_id` de `assignments`, en su propia migración, sin índice ni clave ajena.
- `:start`: con equipo designado, solo un técnico del departamento **y** miembro del equipo (403 si no).
- `IncidentAssigned` añade `designatedTeamId` (nulo si no hay), y el aviso va solo a los miembros del equipo.
- Auditoría: "Equipo: <id>" en el detalle.
- Frontend: en el formulario de asignar, el operador elige "Cualquiera del departamento", un técnico o un equipo; "Empezar" solo a los miembros del equipo designado (lo que haga falta en `GET /users/me` o en otro endpoint, según Q-2).
- Criterios de aceptación: los mismos que los de la parte A (1 a 24), cambiando técnico por equipo, más el `teamId` y el `technicianId` a la vez (422) y el fallo de la consulta de miembros (500, sin aviso parcial, como en la spec 010, criterio 17).

## Impacto en otros módulos

- **identity (Ignacio):**
  - Parte A, backend: solo `UserDirectory.departmentIdsOf`, ya pública. No cambia nada de `identity`.
  - Parte A, frontend: el operador necesita la lista de técnicos de un departamento con su nombre, y hoy solo la tiene el `ADMIN` (`GET /api/v1/users`). Q-1.
  - Parte B: la fachada de equipos, Q-2.
- **search (Javi y Juanjo):** el evento `IncidentAssigned` gana un campo nullable que pueden ignorar; ADR-0019 no cambia (ver "Eventos"). Lo revisa Javi (Q-3).
- **incidents (Fernando, PR #293, `incidents/011`):** ninguno. El acceso del técnico sigue siendo por departamento.
- **frontend (`AssignForm` y `StaffActionPanel`, spec `frontend/002`, de `lifecycle`):** los criterios 19 a 23. Tipos regenerados desde `openapi.json`.
- **`scripts/demo-data` y `scripts/volume-data`:** no cambian (asignan sin técnico; la columna nueva es nullable).

## Supuestos

- `[CONFIRMADO]` `identity` no tiene equipos: no hay ninguna tabla, clase ni endpoint de equipos, y la spec `identity/011` los deja fuera ("Equipos o cuadrillas dentro de un departamento (D-L4): siguen fuera").
- `[CONFIRMADO]` La pertenencia del técnico al departamento se comprueba con `UserDirectory.departmentIdsOf`, que solo cuenta departamentos activos y lanza si la consulta falla (spec `identity/011`).
- `[INFERIDO]` El técnico designado solo limita quién empieza la incidencia y a quién se avisa; no cambia quién la ve ni la cola de nadie.
- `[INFERIDO]` En `:start` se exigen el departamento y ser el designado: si el designado sale del departamento, nadie la empieza hasta que el operador la reasigna, como con un departamento dado de baja (spec 010, criterio 5).
- `[INFERIDO]` En `:assign` no se exige que el técnico tenga un rol concreto más allá de lo que comprueba `departmentIdsOf` (devuelve vacío si no es técnico).
- `[PENDIENTE]` De dónde saca el frontend del operador los técnicos de un departamento (Q-1).
- `[PENDIENTE]` Toda la parte B (Q-2).

## Preguntas abiertas

- **Q-1 (Ignacio, `identity`): técnicos de un departamento para el operador.** El formulario de asignar necesita, para un departamento, sus técnicos activos con `id` y nombre, con el rol `OPERATOR`. Hoy solo existe `GET /api/v1/users` para el `ADMIN`. ¿Lo abre `identity` al `OPERATOR` con un filtro por departamento, o prefiere un endpoint nuevo (por ejemplo, `GET /api/v1/departments/{id}/technicians`)? `lifecycle` no necesita nada más de `identity` en el backend.
- **Q-2 (Ignacio, `identity`): equipos.** ¿Va a tener `identity` equipos de técnicos dentro de un departamento en la v1? Si sí, la forma más sencilla que nos sirve, en `UserDirectory`, con el mismo estilo que `technicianIdsIn` (no lee el usuario actual, sirve desde un listener y lanza si la consulta falla, nunca devuelve vacío por un error):
  - `Optional<Long> departmentOfTeam(Long teamId)`: el departamento del equipo si el equipo existe y está activo; vacío si no.
  - `Set<Long> memberIdsOf(Long teamId)`: los técnicos activos del equipo; vacío si no tiene o no existe.

  Y, para el frontend, listar los equipos activos de un departamento con el rol `OPERATOR`. Con eso, `lifecycle` validaría el `teamId` con el departamento (422 `INVALID_TEAM`), avisaría a `memberIdsOf` y dejaría empezar solo a los miembros (ver "Parte B: equipos"). Si `identity` no va a tener equipos en la v1, la parte B sale de esta spec y D-L4 se queda abierta solo con los equipos.
- **Q-3 (Javi, `search`):** ¿os vale que `IncidentAssigned` lleve `designatedTechnicianId` nullable y que lo ignoréis, sin tocar ADR-0019? ¿Necesitáis en la v1 algo como "asignadas a mí" en la bandeja o el panel? Si sí, sería otra spec y otro ADR.

## Deuda técnica

Se actualiza `docs/specs/lifecycle/deuda-tecnica.md` en la PR del build:

- **D-L4:** con la parte A se actualiza su texto (el operador ya puede encargar a un técnico concreto; faltan los equipos). Se **cierra** cuando estén las dos partes. Si Q-2 deja los equipos fuera de la v1, sigue abierta solo con los equipos y "Revisar cuando" pasa a "`identity` tenga equipos".
- Ninguna entrada nueva.
