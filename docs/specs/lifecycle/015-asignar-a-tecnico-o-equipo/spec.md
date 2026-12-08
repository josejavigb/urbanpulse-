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

- **Parte A (técnico):** decidida. Usa `UserDirectory.departmentIdsOf`, que ya existe, y un endpoint nuevo de `identity` para que el operador vea los técnicos de un departamento (decisión Q-1, con permiso de Ignacio).
- **Parte B (equipos):** decidida (Q-2, Ignacio, 2026-12-08). Los equipos son de `identity` y van en su propia spec, [`identity/014`](../../identity/014-equipos-de-tecnicos/spec.md), con su pantalla de administración en [`frontend/020`](../../frontend/020-equipos-de-tecnicos/spec.md) (#326, PR #327). Esta spec conserva solo lo de `lifecycle`: guardar el equipo designado, `:assign` con técnico o equipo, los avisos a cada miembro, `:start` de los miembros y el trato de un equipo de baja. La regla de aportar con equipo cambia `incidents/011` y espera la respuesta de Fernando (Q-4): hasta entonces, sin plan.

## Alcance

- Incluye, **parte A (técnico)**:
  - `:assign` acepta un `technicianId` opcional, que tiene que pertenecer al departamento elegido (si no, 422 `INVALID_TECHNICIAN`).
  - Se guarda en la asignación, en una columna nueva de `assignments` (`designated_technician_id`), con una migración nueva.
  - `:start`: con técnico designado, solo él puede empezarla; los demás, 403. Sin técnico designado, como ahora (cualquier técnico del departamento, spec 010).
  - Reasignar (`:assign` sobre `ASSIGNED`) cambia o quita el técnico, igual que cambia el departamento.
  - `IncidentAssigned` lleva el técnico designado (nulo si no hay), y el aviso va solo a él (decisión Q-3).
  - Auditoría de `INCIDENT_ASSIGNED` con el técnico.
  - **En `identity` (decisión Q-1):** `GET /api/v1/departments/{id}/technicians`, para `OPERATOR` y `ADMIN`, con solo `id` y nombre de los técnicos activos del departamento.
  - Contrato: `AssignRequest`, `AssignmentResponse`, el error nuevo, el endpoint nuevo y la instantánea `docs/api/openapi.json`.
  - Frontend: el operador elige técnico al asignar (`AssignForm`), con la lista del endpoint nuevo, y el botón "Empezar" solo se muestra al técnico designado (`StaffActionPanel`).
- Incluye, **parte B (equipos), solo lo de `lifecycle`** (ver "Parte B: equipos"):
  - `designated_team_id` en `assignments`, en la misma migración que `designated_technician_id`.
  - `:assign` con un `teamId` opcional del departamento elegido; técnico o equipo, nunca los dos.
  - Avisos a cada miembro del equipo, idempotentes por miembro.
  - `:start` solo para los miembros del equipo designado.
  - Un equipo de baja o sin miembros con una asignación abierta se trata como un departamento de baja.
  - Frontend: el operador elige equipo en `AssignForm`, y "Empezar" solo se muestra a los miembros.
  - La parte de `identity` (tablas, administración, fachada `departmentOfTeam` y `memberIdsOf`, `GET /api/v1/departments/{id}/teams` y sacar al técnico de sus equipos en `setDepartments`) va en la spec `identity/014`, y su pantalla, en `frontend/020` (PR #327).
- Fuera de alcance:
  - Cambiar quién **ve** la incidencia: el ámbito del personal sigue siendo el departamento (spec 010, `incidents/011` y ADR-0019). Designar un técnico (o un equipo) solo limita quién la empieza y a quién se avisa.
  - La cola o el filtro "asignadas a mí" en la bandeja o el panel (`search`): no hace falta en la v1 (decisión Q-3).
  - Reasignar una incidencia en curso (D-L7).
  - Índices nuevos: ninguno, salvo que una medición con la carga por SQL (`EXPLAIN ANALYZE`) los justifique (#301). Ninguna consulta nueva de `lifecycle` filtra por las columnas nuevas.
  - `scripts/demo-data` y `scripts/volume-data`: no cambian. Asignan sin técnico, que sigue siendo válido.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Son los de la parte A; los de la parte B están en "Parte B: equipos".

**Técnicos de un departamento (`identity`, decisión Q-1)**

1. Dado un operador o un administrador y un departamento activo A con técnicos, cuando llama a `GET /api/v1/departments/{A}/technicians`, entonces responde 200 con la lista de los técnicos activos de A, cada uno con solo `id` y `fullName`, ordenada por nombre. La respuesta no lleva correos, roles, fechas ni los demás departamentos del técnico.
2. Dado un departamento sin técnicos, entonces responde 200 con la lista vacía. Dado un departamento dado de baja, también 200 con la lista vacía: `identity` solo cuenta los departamentos activos (spec `identity/011`), y a un departamento de baja no se puede asignar (422 `INVALID_DEPARTMENT`).
3. Dado un id de departamento que no existe, entonces responde 404 `DEPARTMENT_NOT_FOUND` con ProblemDetail.
4. Sin token, responde 401. Con el rol `CITIZEN` o `TECHNICIAN`, 403 `FORBIDDEN`. El rol se comprueba antes que el departamento (un 403 nunca revela si el departamento existe).
5. Leer la lista no deja auditoría: es una consulta.

**Asignar con técnico**

6. Dado un operador y un técnico T del departamento A, cuando asigna una incidencia en `VALIDATED` a A con `technicianId` = T, entonces responde 200, la asignación activa guarda A y T como técnico designado, `technicianId` (quien la acepta) sigue nulo, y el historial (`GET /incidents/{id}/assignments`) lo devuelve en `designatedTechnicianId`.
7. Dado un operador que asigna sin `technicianId`, entonces responde 200 y la asignación no tiene técnico designado: todo funciona como en la spec 010.
8. Dado un `technicianId` que no pertenece a A (es de otro departamento, no es técnico, no existe o A no está entre sus departamentos activos), cuando asigna a A, entonces responde 422 `INVALID_TECHNICIAN` y no cambia nada: ni estado, ni asignación, ni `StatusChange`, ni eventos, ni auditoría.
9. Dado el orden de los errores de `:assign`, entonces es: rol (401, 403), cuerpo (422 `VALIDATION_ERROR`), departamento (422 `INVALID_DEPARTMENT`), técnico (422 `INVALID_TECHNICIAN`), incidencia (404) y estado (409). El técnico se comprueba después del departamento y antes de leer la incidencia, como el departamento en la spec 002 (decisión 8).
10. Dado que la consulta de los departamentos del técnico falla (`UserDirectory.departmentIdsOf` lanza), cuando asigna con `technicianId`, entonces responde 500 `INTERNAL_ERROR` y no cambia nada. Un fallo nunca se trata como "pertenece" ni como "no pertenece".

**Reasignar**

11. Dado una incidencia en `ASSIGNED` con el técnico designado T1 en A, cuando el operador la reasigna a A con T2, entonces se cierra la asignación anterior y la activa tiene T2; si la reasigna sin `technicianId`, la activa no tiene técnico designado; si la reasigna a B con T3 de B, la activa tiene B y T3. Como hoy, se guarda un `StatusChange` `ASSIGNED -> ASSIGNED` y no se publica `IncidentStatusChanged`.
12. Dado una incidencia en `REOPENED`, cuando se asigna con técnico, entonces se comporta como el criterio 6.

**Empezar**

13. Dado una incidencia en `ASSIGNED` con técnico designado T en A, cuando T llama a `:start`, entonces responde 200, pasa a `IN_PROGRESS` y T queda como `technicianId` de la asignación activa.
14. Dado esa misma incidencia, cuando otro técnico de A llama a `:start`, entonces responde 403 `FORBIDDEN` y no cambia nada.
15. Dado una incidencia con técnico designado T y T ya no pertenece a A (el administrador lo quitó del departamento o A se dio de baja), cuando T llama a `:start`, entonces responde 403 `FORBIDDEN`: se exige el departamento (spec 010) **y** ser el designado. La incidencia sigue en `ASSIGNED` hasta que el operador la reasigna, igual que con un departamento de baja (spec 010, criterio 5).
16. Dado una incidencia sin técnico designado, cuando un técnico de A llama a `:start`, entonces responde 200, como en la spec 010.
17. Dado el orden de los errores de `:start`, entonces sigue siendo el de la spec 010 (criterio 6): rol, 404, 409 y, por último, 403 si no es del departamento o no es el designado.

**Evento y avisos**

18. Dado una asignación con técnico T, cuando se confirma, entonces se publica `IncidentAssigned` con `designatedTechnicianId` = T; sin técnico, con `designatedTechnicianId` nulo. Lo demás del evento no cambia (spec 010, criterios 9 a 11).
19. Dado `IncidentAssigned` con técnico T, cuando se procesa, entonces solo T recibe un aviso ("Se te ha asignado la incidencia: «<título>»"), con correo si lo tiene activado, y ningún otro técnico del departamento. No se consulta `technicianIdsIn`.
20. Dado `IncidentAssigned` sin técnico, entonces se avisa a todos los técnicos del departamento, como en la spec 010.
21. Dado el mismo evento entregado dos veces, entonces T no recibe un segundo aviso ni un segundo correo. La clave de idempotencia es la misma de la spec 010 (`IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`), única por destinatario.
22. Dado una reasignación de T1 a T2, entonces solo se avisa a T2 (decisión P-3 de la spec 010: al anterior no se le avisa).

**Auditoría**

23. Dado una asignación con técnico T, entonces la entrada `INCIDENT_ASSIGNED` incluye "Técnico: T" en el detalle, después del departamento. Sin técnico, el detalle no cambia.

**Frontend (Vitest, Testing Library y MSW)**

24. Dado un operador en el formulario de asignar, cuando elige un departamento, entonces se piden sus técnicos a `GET /api/v1/departments/{id}/technicians` y aparece un campo "Técnico (opcional)" con la opción por defecto "Cualquiera del departamento" y un técnico por opción, con su nombre. Al cambiar de departamento, el técnico elegido se borra y se carga la lista nueva.
25. Dado que el operador elige un técnico y envía, entonces la petición `:assign` lleva `technicianId`; si deja "Cualquiera del departamento", no lo lleva.
26. Dado que la API responde 422 `INVALID_TECHNICIAN`, entonces se muestra el error en el campo del técnico y el formulario sigue abierto.
27. Dado que falla la carga de los técnicos, o el departamento no tiene técnicos, entonces se avisa en el campo, se puede asignar solo al departamento y la pantalla no se rompe.
28. Dado un técnico que ve una incidencia en `ASSIGNED` cuya asignación activa tiene otro técnico designado, entonces no ve "Empezar", aunque sea del departamento. Si el designado es él (`designatedTechnicianId` = su id en `GET /users/me`) y es del departamento, lo ve. Sin técnico designado, se aplica la regla de la spec 010 (criterios 19 a 22). El servidor sigue protegiendo con 403 (criterio 14).

**General**

29. Tests unitarios:
    - `lifecycle`: `AssignmentService`, `StatusChangeService`, `NotificationListener` y `LifecycleAudit`, con `UserDirectory` simulado (`@MockitoBean`).
    - `identity`: el servicio del endpoint nuevo (solo técnicos activos de un departamento activo, orden por nombre, 404).
30. Tests web, con ProblemDetail en todos los errores:
    - `:assign`: 401, 403, 422 `VALIDATION_ERROR` y 422 `INVALID_TECHNICIAN`.
    - `:start`: 403 `FORBIDDEN` al técnico que no es el designado.
    - `GET /departments/{id}/technicians`: 200 sin correos ni roles en el JSON, 401, 403 para `CITIZEN` y `TECHNICIAN` y 404.
31. Tests de integración con Testcontainers (`postgres:16`):
    - Asignar con técnico → aviso solo a él → `:start` de otro técnico del departamento (403) y del designado (200).
    - Reasignar quitando el técnico → aviso al departamento → `:start` de cualquiera del departamento.
    - El endpoint de `identity` con datos reales: técnicos de dos departamentos, uno dado de baja.
32. Después, la migración pasa con `ddl-auto: validate`, y `ModularityTests`, `OpenApiContractTest` y `./mvnw -B verify` pasan enteros; en el frontend, `npm run lint`, `npm run build` y `npm test`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents/{id}:assign` | OPERATOR | `AssignRequest` | 200 `IncidentResponse` | 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`, `INCIDENT_LOCKED` o el conflicto de asignación, 422 `VALIDATION_ERROR`, `INVALID_DEPARTMENT`, **`INVALID_TECHNICIAN` o `INVALID_TEAM` (nuevos)** |
| POST | `/api/v1/incidents/{id}:start` | TECHNICIAN | — | 200 `IncidentResponse` | Sin cambios: 403 `FORBIDDEN` también si no es el técnico designado |
| GET | `/api/v1/incidents/{id}/assignments` | OPERATOR, TECHNICIAN, ADMIN | — | 200 `CursorPage<AssignmentResponse>` | Sin cambios |
| GET | **`/api/v1/departments/{id}/technicians` (nuevo, `identity`)** | OPERATOR, ADMIN | — | 200 `List<DepartmentTechnicianResponse>` | 401, 403 `FORBIDDEN`, 404 `DEPARTMENT_NOT_FOUND` |

```java
// web de lifecycle (interno): technicianId y teamId opcionales, nunca los dos (parte B)
record AssignRequest(@NotNull Long departmentId, Long technicianId, Long teamId,
                     @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {}

// API pública de lifecycle: campos nuevos al final; technicianId sigue siendo quien la acepta con :start
record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                          Instant startedAt, Instant endedAt, Long designatedTechnicianId, Long designatedTeamId) {}

// web de identity (interno): solo lo que necesita el formulario del operador, sin correo ni rol
record DepartmentTechnicianResponse(Long id, String fullName) {}
```

- Error nuevo `InvalidTechnicianException` en el paquete raíz de `lifecycle`, que extiende `shared.DomainException`: 422, `code` `INVALID_TECHNICIAN`, "El técnico no pertenece al departamento elegido".
- Error nuevo `InvalidTeamException` (parte B), igual: 422, `code` `INVALID_TEAM`, "El equipo no está disponible en el departamento elegido".
- Los endpoints de equipos (`GET /api/v1/departments/{id}/teams` y la administración) son de la spec `identity/014`.
- El endpoint de técnicos es una lista sin paginar, como `GET /api/v1/departments`: un departamento tiene pocos técnicos y el formulario los necesita todos. Reutiliza `DepartmentNotFoundException` (404 `DEPARTMENT_NOT_FOUND`), que ya existe.
- Cambios compatibles: el campo de la petición es opcional, el de la respuesta es nuevo y el endpoint también. Se regenera `docs/api/openapi.json` (spec `identity/007`) y los tipos del frontend.

## Eventos (ADR-0004)

- Publica, cambiado (API pública de `lifecycle`):

  ```java
  /**
   * ... designatedTechnicianId y designatedTeamId: el técnico o el equipo que eligió el operador, o nulos si la
   * asignación es a todo el departamento (spec 015). Nunca los dos a la vez.
   */
  public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt, Long designatedTechnicianId,
                                 Long designatedTeamId) {}
  ```

- **Por qué lleva el técnico:** el aviso tiene que salir solo de los campos del evento, para ser idempotente y no depender de lo que haya en la tabla cuando se procese (una reasignación posterior). Leer la asignación en el listener sería otra consulta y otro método del repositorio para lo mismo.
- **`search` lo ignora (decisión Q-3):** cuando `search` consuma `IncidentAssigned` para el panel, solo usará `incidentId`, `departmentId` y `occurredAt` (DD-006, 7.2). El ámbito del técnico sigue saliendo de `departmentIdsOf` e `incidentIdsAssignedTo` (ADR-0019, DD-006 7.5): designar un técnico no cambia quién ve la incidencia, así que el ADR-0019 no cambia.
- Publica, sin cambios: `IncidentStatusChanged` (solo si cambia el estado) y `AuditableAction` `INCIDENT_ASSIGNED` (con el técnico en el detalle) e `INCIDENT_STARTED`.
- Consume, cambiado: `IncidentAssigned` en `NotificationListener`, con los destinatarios de los criterios 19 y 20. Mensaje nuevo en `NotificationMessages`.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__lifecycle_add_assignment_designated_technician_and_team.sql` (con un instante posterior a las migraciones de las PR abiertas de `lifecycle`; se comprueba al escribir el plan):

```sql
alter table assignments add column designated_technician_id bigint;
alter table assignments add column designated_team_id bigint;
alter table assignments add constraint assignments_designated_one_check
    check (designated_technician_id is null or designated_team_id is null);
```

- Nulas: las asignaciones existentes y las que se hacen sin técnico ni equipo. Sin clave ajena (ADR-0003): son ids de `identity`, como `technician_id`. La restricción impide un técnico y un equipo a la vez también en la base de datos.
- Sin índice: `:start` lee la asignación activa por el índice único que ya existe, y nada filtra por esta columna.
- Columna aparte, no `technician_id`: `technician_id` es "quien la aceptó" y el contrato y el historial lo documentan así ("nulo hasta que un técnico acepta", spec 002). Reutilizarla mezclaría "a quién se encargó" con "quién la empezó", y el historial no podría distinguir una incidencia encargada de una ya aceptada.
- El endpoint de `identity` no necesita migración: lee las tablas de usuarios y departamentos del técnico que ya existen (spec `identity/011`). Sin índice nuevo salvo que una medición lo justifique.

## Parte B: equipos

> **Estado:** decidida (Q-2, Ignacio, 2026-12-08). La parte de `identity` está en la spec [`identity/014`](../../identity/014-equipos-de-tecnicos/spec.md) y su pantalla en [`frontend/020`](../../frontend/020-equipos-de-tecnicos/spec.md) (#326, PR #327). Aquí queda solo lo de `lifecycle`. La regla de aportar espera a Fernando (Q-4).

Origen: **[Reglas del proyecto]** ADR-0003, ADR-0004, ADR-0005, "Bloques y propiedad" de `AGENTS.md` y las specs `identity/014` y `lifecycle/010`. **[Apuntes]** *Idempotent Consumer*, una sola fuente de verdad sin escritura doble ni consistencia eventual.

### `lifecycle` guarda solo el id del equipo

- **[Reglas del proyecto]** `designated_team_id` en `assignments`, sin relación JPA ni clave ajena entre módulos.
- **[Apuntes]** No copia los miembros: pregunta a `UserDirectory.departmentOfTeam` y `memberIdsOf` (spec `identity/014`) en el momento de decidir (al asignar, al avisar y en `:start`). Una sola fuente de verdad, sin escritura doble ni consistencia eventual; en un monolito (ADR-0001) preguntar es una llamada en el mismo proceso.

### `:assign` con técnico o equipo

- `teamId` opcional del departamento elegido. Técnico o equipo, nunca los dos: con los dos, 422 `VALIDATION_ERROR`.
- Si `departmentOfTeam(teamId)` no es el departamento elegido (equipo inexistente, de baja, de otro departamento o de un departamento de baja) o `memberIdsOf` está vacío: 422 `INVALID_TEAM`, en el mismo punto del orden de errores que `INVALID_TECHNICIAN`. Si la fachada lanza: 500 y no cambia nada.
- `IncidentAssigned` lleva `designatedTeamId`; `search` lo ignora (Q-3). Auditoría: "Equipo: <id>" en `INCIDENT_ASSIGNED`.

### Avisos por miembro, idempotentes

- Van a cada miembro (`memberIdsOf`), no al departamento. **[Apuntes]** *Idempotent Consumer*: misma clave que la spec 010 (`IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`), única por destinatario. Si el evento se reentrega, o la consulta falla y se reintenta (ADR-0004), nadie recibe un aviso ni un correo repetido.

### `:start` de los miembros

- Solo un técnico del departamento **y** miembro del equipo designado (`memberIdsOf`); los demás, 403 `FORBIDDEN`.

### Equipo de baja o sin miembros con una asignación abierta

- Mismo trato que un departamento de baja (spec 010, criterio 5): sigue en `ASSIGNED`, `:start` da 403 a todos y el operador la reasigna. Al procesar el aviso, si el equipo ya no cuenta, no se avisa y el evento se da por procesado (spec 010, criterio 15).
- **[Reglas del proyecto]** `identity` no puede impedir la baja de un equipo con asignaciones abiertas: sería P1 → P3 y un ciclo.

### Aportar con equipo (pendiente de Q-4)

- Propuesta para `incidents/011`: aportan quien hizo `:start` o, antes, el técnico designado o los miembros del equipo designado. Hasta que Fernando responda, sin plan.

### Criterios de la parte B

- Los de la parte A (6 a 28), cambiando técnico por equipo y "solo a él" por "a cada miembro".
- `technicianId` y `teamId` a la vez: 422 `VALIDATION_ERROR`; equipo no válido: 422 `INVALID_TEAM`.
- Fallo de `memberIdsOf` al avisar: el listener falla sin aviso parcial que impida reintentar; al reenviarse, ningún miembro recibe un aviso repetido.
- Equipo de baja o sin miembros con asignación abierta: `:start` da 403 a todos y la reasignación funciona.
- Frontend: `AssignForm` ofrece los equipos de `GET /api/v1/departments/{id}/teams` (técnico o equipo, no los dos) y "Empezar" solo a los miembros.
- Unitarios, web e integración con Testcontainers en `lifecycle`, y Vitest con MSW en `AssignForm` y `StaffActionPanel`.

## Impacto en otros módulos

- **identity (Ignacio):**
  - Parte A: `UserDirectory.departmentIdsOf`, ya pública, y el endpoint nuevo `GET /api/v1/departments/{id}/technicians` (Q-1), con permiso de Ignacio. Criterios 1 a 5.
  - Parte B: spec `identity/014` y pantalla `frontend/020` (PR #327). Esta PR solo usa su fachada y su listado.
- **search (Javi y Juanjo):** `IncidentAssigned` gana dos campos nullables que `search` ignora (Q-3).
- **incidents (Fernando, `incidents/011`):** la regla de aportar con equipo (Q-4, pendiente).
- **frontend (`AssignForm` y `StaffActionPanel`, de `lifecycle`):** criterios 24 a 28 y los de la parte B.
- **`scripts/demo-data` y `scripts/volume-data`:** no cambian.

## Supuestos

- `[CONFIRMADO]` Los equipos son de `identity` (spec `identity/014`); `lifecycle` guarda solo el id y pregunta a la fachada (Ignacio, Q-2).
- `[CONFIRMADO]` La pertenencia del técnico al departamento se comprueba con `UserDirectory.departmentIdsOf` (spec `identity/011`).
- `[CONFIRMADO]` Designar técnico o equipo no cambia quién ve la incidencia (Javi, Q-3).
- `[INFERIDO]` En `:start` se exigen el departamento y ser el designado o miembro del equipo designado.
- `[INFERIDO]` En `:assign` no se exige un rol concreto más allá de lo que comprueba `departmentIdsOf`.
- `[PENDIENTE]` La regla de aportar con equipo (Q-4).

## Decisiones

- **Q-1. Técnicos de un departamento para el operador (Ignacio, revisión de la #317, 2026-12-07).** Endpoint nuevo `GET /api/v1/departments/{id}/technicians`, para `OPERATOR` y `ADMIN`, con solo `id` y nombre. Criterios 1 a 5.
- **Q-2. Equipos (Ignacio, comentario en la #317, 2026-12-08).** Entran en la v1 por el RF11. Equipo en `identity` con baja lógica, `lifecycle` solo con el id y preguntando a la fachada, y el mismo trato que un departamento de baja. La parte de `identity` va en su propia spec (`identity/014`), con la pantalla en `frontend/020`; sacar al técnico de sus equipos va en `setDepartments`, en la misma transacción y con su auditoría. La hace José y la revisa Ignacio.
- **Q-3. `IncidentAssigned` y `search` (Javi, comentario en la #317, 2026-12-07).** `search` ignora los campos del técnico y el equipo designados; el ADR-0019 no cambia; "asignadas a mí" no hace falta en la v1.

## Preguntas abiertas

- **Q-4 (Fernando, `incidents/011`):** con equipos, aportarían quien hizo `:start` o, antes, el técnico designado o los miembros del equipo designado. ¿Te vale? Hasta que conteste, sin plan.

## Deuda técnica

Se actualiza `docs/specs/lifecycle/deuda-tecnica.md` en la PR del build:

- **D-L4:** se **cierra** cuando estén el técnico (parte A), los equipos de `identity/014` y la parte B.
- Ninguna entrada nueva.
