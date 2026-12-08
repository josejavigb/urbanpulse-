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
- **Parte B (equipos):** es una **propuesta pendiente de la respuesta de Ignacio** (Q-2). Ignacio respondió en su revisión de la #317 que los equipos no entraban en la v1; la propuesta de "Parte B" explica por qué sin equipos el RF11 queda incompleto y cómo hacerlos con el menor coste. No pasa a plan hasta que se resuelva Q-2.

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
- Incluye, **parte B (equipos), como propuesta pendiente de Q-2**: equipos en `identity` y un `teamId` opcional en `:assign` (ver "Parte B: equipos — Propuesta (pendiente de la respuesta de Nacho)"). Nada de la parte B se planifica ni se implementa hasta que Ignacio responda.
- Fuera de alcance:
  - Cambiar quién **ve** la incidencia: el ámbito del personal sigue siendo el departamento (spec 010, `incidents/011` y ADR-0019). Designar un técnico (o un equipo) solo limita quién la empieza y a quién se avisa.
  - La cola o el filtro "asignadas a mí" en la bandeja o el panel (`search`): no hace falta en la v1 (decisión Q-3).
  - Reasignar una incidencia en curso (D-L7).
  - Índices nuevos: ninguno, salvo que una medición con la carga por SQL (`EXPLAIN ANALYZE`) los justifique (#301). Ninguna consulta nueva de `lifecycle` filtra por las columnas nuevas.
  - `scripts/demo-data` y `scripts/volume-data`: no cambian. Asignan sin técnico, que sigue siendo válido.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Son los de la parte A; los de la parte B están en su propuesta.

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
| POST | `/api/v1/incidents/{id}:assign` | OPERATOR | `AssignRequest` | 200 `IncidentResponse` | 401, 403 `FORBIDDEN`, 404 `INCIDENT_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`, `INCIDENT_LOCKED` o el conflicto de asignación, 422 `VALIDATION_ERROR`, `INVALID_DEPARTMENT` o **`INVALID_TECHNICIAN` (nuevo)** |
| POST | `/api/v1/incidents/{id}:start` | TECHNICIAN | — | 200 `IncidentResponse` | Sin cambios: 403 `FORBIDDEN` también si no es el técnico designado |
| GET | `/api/v1/incidents/{id}/assignments` | OPERATOR, TECHNICIAN, ADMIN | — | 200 `CursorPage<AssignmentResponse>` | Sin cambios |
| GET | **`/api/v1/departments/{id}/technicians` (nuevo, `identity`)** | OPERATOR, ADMIN | — | 200 `List<DepartmentTechnicianResponse>` | 401, 403 `FORBIDDEN`, 404 `DEPARTMENT_NOT_FOUND` |

```java
// web de lifecycle (interno): technicianId opcional; teamId llegaría con la parte B
record AssignRequest(@NotNull Long departmentId, Long technicianId,
                     @NotBlank @Size(max = ReasonLimits.MAX_REASON_LENGTH) String reason) {}

// API pública de lifecycle: campo nuevo al final; technicianId sigue siendo quien la acepta con :start
record AssignmentResponse(Long id, Long incidentId, Long departmentId, Long technicianId, Long assignedBy,
                          Instant startedAt, Instant endedAt, Long designatedTechnicianId) {}

// web de identity (interno): solo lo que necesita el formulario del operador, sin correo ni rol
record DepartmentTechnicianResponse(Long id, String fullName) {}
```

- Error nuevo `InvalidTechnicianException` en el paquete raíz de `lifecycle`, que extiende `shared.DomainException`: 422, `code` `INVALID_TECHNICIAN`, "El técnico no pertenece al departamento elegido".
- El endpoint de técnicos es una lista sin paginar, como `GET /api/v1/departments`: un departamento tiene pocos técnicos y el formulario los necesita todos. Reutiliza `DepartmentNotFoundException` (404 `DEPARTMENT_NOT_FOUND`), que ya existe.
- Cambios compatibles: el campo de la petición es opcional, el de la respuesta es nuevo y el endpoint también. Se regenera `docs/api/openapi.json` (spec `identity/007`) y los tipos del frontend.

## Eventos (ADR-0004)

- Publica, cambiado (API pública de `lifecycle`):

  ```java
  /** ... designatedTechnicianId: el técnico que eligió el operador, o nulo si la asignación es a todo el departamento (spec 015). */
  public record IncidentAssigned(Long incidentId, Long departmentId, Instant occurredAt, Long designatedTechnicianId) {}
  ```

- **Por qué lleva el técnico:** el aviso tiene que salir solo de los campos del evento, para ser idempotente y no depender de lo que haya en la tabla cuando se procese (una reasignación posterior). Leer la asignación en el listener sería otra consulta y otro método del repositorio para lo mismo.
- **`search` lo ignora (decisión Q-3):** cuando `search` consuma `IncidentAssigned` para el panel, solo usará `incidentId`, `departmentId` y `occurredAt` (DD-006, 7.2). El ámbito del técnico sigue saliendo de `departmentIdsOf` e `incidentIdsAssignedTo` (ADR-0019, DD-006 7.5): designar un técnico no cambia quién ve la incidencia, así que el ADR-0019 no cambia.
- Publica, sin cambios: `IncidentStatusChanged` (solo si cambia el estado) y `AuditableAction` `INCIDENT_ASSIGNED` (con el técnico en el detalle) e `INCIDENT_STARTED`.
- Consume, cambiado: `IncidentAssigned` en `NotificationListener`, con los destinatarios de los criterios 19 y 20. Mensaje nuevo en `NotificationMessages`.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__lifecycle_add_assignment_designated_technician.sql` (con un instante posterior a las migraciones de las PR abiertas de `lifecycle`; se comprueba al escribir el plan):

```sql
alter table assignments add column designated_technician_id bigint;
```

- Nula: las asignaciones existentes y las que se hacen sin técnico. Sin clave ajena (ADR-0003): es un id de `identity`, como `technician_id`.
- Sin índice: `:start` lee la asignación activa por el índice único que ya existe, y nada filtra por esta columna.
- Columna aparte, no `technician_id`: `technician_id` es "quien la aceptó" y el contrato y el historial lo documentan así ("nulo hasta que un técnico acepta", spec 002). Reutilizarla mezclaría "a quién se encargó" con "quién la empezó", y el historial no podría distinguir una incidencia encargada de una ya aceptada.
- El endpoint de `identity` no necesita migración: lee las tablas de usuarios y departamentos del técnico que ya existen (spec `identity/011`). Sin índice nuevo salvo que una medición lo justifique.

## Parte B: equipos — Propuesta (pendiente de la respuesta de Nacho)

> **Estado:** propuesta. Ignacio respondió en la revisión de la #317 (2026-12-07) que los equipos no entraban en la v1. Esta sección le pide que lo reconsidere (Q-2) y deja escrito cómo se harían. No se planifica ni se implementa nada de ella hasta que responda.

### Por qué hace falta

- El RF11 dice "asignar a un departamento, equipo o técnico". Sin equipos, el RF queda incompleto y D-L4 sigue abierta para la entrega final.
- El técnico designado no cubre el caso del equipo: una brigada de tres técnicos de alumbrado que salen juntos no es un técnico. Designar a uno deja a los otros dos sin aviso y sin poder aportar evidencias.

### Origen de cada decisión

Cada punto de la propuesta lleva su origen:

- **[Reglas del proyecto]:** ADR-0003 (módulos por dominio, API pública en el paquete raíz), "Bloques y propiedad" de `AGENTS.md` (cada bloque es dueño de sus entidades, se referencia por id, sin `@ManyToOne` entre módulos, sin ciclos), ADR-0004 (eventos con entrega al menos una vez), ADR-0005 (Flyway) y las specs `identity/004`, `identity/011` y `lifecycle/010`.
- **[Apuntes]:** patrones de la asignatura: *Idempotent Consumer*, *Event-Carried State Transfer*, escritura doble (*dual write*) y consistencia eventual.

### Propiedad: el equipo es de `identity`

- **[Reglas del proyecto]** El equipo es una entidad de `identity`, que ya es dueño de los usuarios y de los departamentos (ADR-0003, bloque P1). Un equipo agrupa técnicos de un departamento: ponerlo en `lifecycle` obligaría a `lifecycle` a gestionar pertenencias de usuarios, que no son suyas.
- Un equipo pertenece a **un** departamento y tiene un **nombre único dentro de ese departamento** (dos departamentos pueden tener un equipo "Brigada 1").
- Se da de baja con **baja lógica**, como las categorías y los departamentos (specs `identity/004` y `identity/006`): no se borra, deja de contar para asignaciones nuevas y se puede reactivar.
- Sus **miembros** son técnicos con ese departamento entre sus departamentos activos. Un técnico puede estar en varios equipos.
- **Si un técnico deja el departamento** (el `ADMIN` lo quita con `PUT /api/v1/users/{id}/departments`), `identity` lo saca de los equipos de ese departamento **en la misma transacción**, y lo deja en la auditoría de ese cambio. Así nunca hay un miembro de un equipo que no sea del departamento del equipo. Si vuelve al departamento, no vuelve solo a sus equipos: el `ADMIN` lo añade de nuevo. Las asignaciones de ese equipo siguen igual: los demás miembros las pueden empezar; si el equipo se queda sin miembros, se aplica la regla de "Equipo de baja o sin miembros".
- Si el **departamento** del equipo se da de baja, sus equipos dejan de contar con él (la fachada responde como si el equipo estuviera de baja), sin tocar la fila del equipo: si el departamento se reactiva, sus equipos vuelven a contar.

### `lifecycle` guarda solo el id del equipo

- **[Reglas del proyecto]** `lifecycle` guarda el id del equipo designado en una columna nueva de `assignments` (`designated_team_id`), sin relación JPA ni clave ajena entre módulos, igual que `department_id`, `technician_id` y `designated_technician_id`.
- `lifecycle` pregunta a la fachada de `identity` **en el momento de decidir**: al avisar, en `:start` y en la regla de aportar. No guarda copia de los miembros.
- **Por qué no se copian los miembros a `lifecycle`:**
  - **Una sola fuente de verdad:** los miembros viven en `identity`. Si `lifecycle` tuviera su copia, habría dos respuestas a "¿quién está en el equipo?" y podrían no coincidir.
  - **[Apuntes]** Sin **escritura doble**: copiar exigiría escribir el cambio de miembros en `identity` y en `lifecycle`; si una de las dos escrituras falla, quedan distintas.
  - **[Apuntes]** Sin **consistencia eventual**: si la copia se actualizase con eventos, habría un intervalo en el que un técnico ya sacado del equipo aún podría empezar la incidencia, o uno recién añadido aún no podría.
  - **[Apuntes]** Copiar solo tendría sentido con **Event-Carried State Transfer**: que el evento lleve el estado para que el consumidor no tenga que preguntar al productor, porque está en otro proceso, es lento o puede no estar disponible. En un monolito (ADR-0001), la fachada de `identity` es una llamada dentro del mismo proceso y a la misma base de datos: preguntar es más barato y más simple que mantener una copia.

### Fachada mínima de `identity`

En `UserDirectory`, con el mismo estilo que `technicianIdsIn`: no lee el usuario actual ni exige rol (sirve desde un listener) y lanza si la consulta falla, nunca devuelve vacío por un error.

- `Optional<Long> departmentOfTeam(Long teamId)`: el departamento del equipo, si el equipo existe y está activo y su departamento también; vacío si no.
- `Set<Long> memberIdsOf(Long teamId)`: los miembros del equipo (técnicos del departamento del equipo); vacío si no tiene, si no existe o si está de baja.

Y para el formulario del operador: `GET /api/v1/departments/{id}/teams`, para `OPERATOR` y `ADMIN`, con los equipos activos del departamento (`id`, nombre y número de miembros), con el mismo estilo que el endpoint de técnicos de la parte A.

### Qué hace `lifecycle` con un equipo

- `:assign` acepta un `teamId` opcional del departamento elegido. **Técnico o equipo, nunca los dos:** con `technicianId` y `teamId` a la vez, 422 `VALIDATION_ERROR`. Si el equipo no existe, está de baja, no es del departamento elegido o no tiene miembros: 422 `INVALID_TEAM`, en el mismo punto del orden de errores que `INVALID_TECHNICIAN`.
- `IncidentAssigned` añade `designatedTeamId` (nulo si no hay). `search` lo ignora igual que `designatedTechnicianId`.
- **Avisos:** van a cada miembro del equipo (`memberIdsOf`), no al departamento. **[Apuntes]** Son idempotentes por miembro y asignación (*Idempotent Consumer*), con la misma clave que los avisos de la spec 010 (`IncidentAssigned:<incidentId>:<departmentId>:<occurredAt>`, única por destinatario). Si el evento se entrega dos veces, o la consulta de miembros falla a mitad y se reintenta (ADR-0004), ningún miembro recibe un aviso ni un correo repetido.
- **`:start`:** solo un técnico del departamento **y** miembro del equipo designado; los demás, 403.
- **Aportar (regla de `incidents/011`):** con equipo designado, aportan comentarios y evidencias los miembros del equipo, no solo quien hizo `:start`, porque el equipo trabaja junto. La interfaz de la asignación vigente que define `incidents` y que implementa `lifecycle` (`incidents/011`) tendría que responder "quién puede aportar": quien la empezó, o los miembros del equipo designado. `lifecycle` los resuelve con `memberIdsOf`, así que no hay dependencia nueva ni ciclo. Lo revisa Fernando.
- Auditoría: "Equipo: <id>" en el detalle de `INCIDENT_ASSIGNED`.

### Equipo de baja o sin miembros con una asignación abierta

- Mismo trato que un departamento de baja en la spec 010 (criterio 5): la incidencia sigue en `ASSIGNED`, nadie la puede empezar (403) y el operador la reasigna a otro equipo, a un técnico o a todo el departamento.
- Al procesar el aviso, si el equipo ya está de baja o sin miembros, no se crea ningún aviso y el evento se da por procesado (como la spec 010, criterio 15).
- **Por qué este trato:**
  - Es la regla que ya usamos y conocemos: no inventa un estado nuevo ni una reasignación automática.
  - Reasignar es una decisión del operador (RF11), no del sistema: si `lifecycle` reasignara solo al departamento, avisaría a técnicos que nadie eligió.
  - **[Reglas del proyecto]** `identity` no puede impedir la baja de un equipo con asignaciones abiertas, porque tendría que preguntar a `lifecycle`: sería una dependencia P1 → P3 y un ciclo, que el proyecto prohíbe.
  - Si los miembros cambian, el cambio cuenta en la siguiente petición, como una baja de departamento (`incidents/011`).

### Administración de equipos (`identity`)

- El `ADMIN` crea equipos, los renombra, los da de baja y los reactiva, y gestiona sus miembros. Rutas bajo `/api/v1/departments/{id}/teams`, con los mismos códigos que las de departamentos (404 `TEAM_NOT_FOUND`, 409 `TEAM_NAME_TAKEN` y 422 si un miembro no es técnico del departamento).
- **[Reglas del proyecto]** Cada cambio publica `shared.AuditableAction` (spec `identity/008`): `TEAM_CREATED`, `TEAM_UPDATED`, `TEAM_DEACTIVATED`, `TEAM_ACTIVATED` y `TEAM_MEMBERS_CHANGED`, dentro de la transacción y solo si cambia algo.
- Pantalla en `/admin/teams`, coherente con las de `identity` (`/admin/departments` y `/admin/technicians`): lista por departamento, alta, renombrado, baja y miembros elegidos entre los técnicos del departamento.
- Migración nueva de `identity` con dos tablas (`teams` y `team_members`), sin índices aparte de las claves y la unicidad del nombre dentro del departamento.
- **Sin tecnología nueva ni ADR:** es una entidad nueva dentro de un módulo que ya existe, con las herramientas que ya usamos (JPA, Flyway, eventos de auditoría y React).

### Criterios de la parte B (si se aprueba)

- Los de la parte A (6 a 28), cambiando técnico por equipo y "solo a él" por "a cada miembro".
- `technicianId` y `teamId` a la vez: 422 `VALIDATION_ERROR`.
- Equipo de baja, de otro departamento, sin miembros o inexistente al asignar: 422 `INVALID_TEAM`.
- Fallo de `memberIdsOf` al avisar: el listener falla, sin aviso parcial que impida reintentar; al reenviarse, ningún miembro recibe un aviso repetido (spec 010, criterio 17).
- Un técnico que sale del departamento deja de ser miembro de sus equipos en la misma transacción, y queda en la auditoría.
- Equipo de baja o sin miembros con una asignación abierta: `:start` da 403 a todos, y la reasignación funciona.
- Administración: 401, 403 para quien no es `ADMIN`, 404, 409 y 422, cada cambio con su auditoría.
- Tests unitarios, web e integración con Testcontainers en `identity` y `lifecycle`, y Vitest con MSW en `/admin/teams` y en `AssignForm`.

## Impacto en otros módulos

- **identity (Ignacio):**
  - Parte A, backend: `UserDirectory.departmentIdsOf`, ya pública, y el **endpoint nuevo** `GET /api/v1/departments/{id}/technicians` (decisión Q-1). Lo añade esta spec **con el permiso de Ignacio** (su revisión de la #317): un controlador y una consulta de lectura en `identity`, sin cambiar sus entidades, su esquema ni su fachada. Ignacio revisa esa parte de la PR. Criterios 1 a 5.
  - Parte B: la entidad equipo, su fachada, su administración y su pantalla. Propuesta pendiente de Q-2.
- **search (Javi y Juanjo):** el evento `IncidentAssigned` gana un campo nullable que `search` ignora; ADR-0019 no cambia y "asignadas a mí" no hace falta en la v1 (decisión Q-3).
- **incidents (Fernando, `incidents/011`):** parte A, ninguno: el acceso del técnico sigue siendo por departamento y aporta quien la empezó. Parte B (propuesta): la regla de aportar con un equipo designado (ver "Qué hace `lifecycle` con un equipo").
- **frontend (`AssignForm` y `StaffActionPanel`, spec `frontend/002`, de `lifecycle`):** los criterios 24 a 28. Tipos regenerados desde `openapi.json`.
- **`scripts/demo-data` y `scripts/volume-data`:** no cambian (asignan sin técnico; la columna nueva es nullable).

## Supuestos

- `[CONFIRMADO]` `identity` no tiene equipos: no hay ninguna tabla, clase ni endpoint de equipos, y la spec `identity/011` los deja fuera ("Equipos o cuadrillas dentro de un departamento (D-L4): siguen fuera").
- `[CONFIRMADO]` La pertenencia del técnico al departamento se comprueba con `UserDirectory.departmentIdsOf`, que solo cuenta departamentos activos y lanza si la consulta falla (spec `identity/011`).
- `[CONFIRMADO]` El técnico designado solo limita quién empieza la incidencia y a quién se avisa; no cambia quién la ve ni la cola de nadie (Javi, Q-3).
- `[INFERIDO]` En `:start` se exigen el departamento y ser el designado: si el designado sale del departamento, nadie la empieza hasta que el operador la reasigna, como con un departamento dado de baja (spec 010, criterio 5).
- `[INFERIDO]` En `:assign` no se exige que el técnico tenga un rol concreto más allá de lo que comprueba `departmentIdsOf` (devuelve vacío si no es técnico).
- `[PENDIENTE]` Toda la parte B (Q-2).

## Decisiones

- **Q-1. Técnicos de un departamento para el operador (Ignacio, revisión de la #317, 2026-12-07).** Endpoint nuevo `GET /api/v1/departments/{id}/technicians`, para `OPERATOR` y `ADMIN`, con solo `id` y nombre de los técnicos activos del departamento. No se abre `GET /api/v1/users` al operador, porque le daría correos y roles de todo el personal. Va en `identity`, con permiso de Ignacio para añadirlo en esta spec. Criterios 1 a 5.
- **Q-3. `IncidentAssigned` y `search` (Javi, comentario en la #317, 2026-12-07).** `IncidentAssigned` lleva `designatedTechnicianId`, que puede ser nulo. `search` lo ignora: para el panel solo usará `incidentId`, `departmentId` y `occurredAt`. El ADR-0019 no cambia. "Asignadas a mí" no hace falta en la v1: el ámbito del técnico en la bandeja y el mapa sigue siendo por departamento; si llega a hacer falta, irá en otra spec con su ADR.

## Preguntas abiertas

- **Q-2 (Ignacio, `identity`):** Equipos en identity: ¿te parece bien esta propuesta? ¿La haces tú, o prefieres que la haga yo y tú la revisas?

## Deuda técnica

Se actualiza `docs/specs/lifecycle/deuda-tecnica.md` en la PR del build:

- **D-L4:** con la parte A se actualiza su texto (el operador ya puede encargar a un técnico concreto; faltan los equipos). Se **cierra** cuando estén el técnico (parte A) y los equipos (parte B).
- Ninguna entrada nueva.
