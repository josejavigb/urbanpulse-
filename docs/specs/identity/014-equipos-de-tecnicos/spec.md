---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF11, RF18]        # la parte de identity de la deuda D-L4 de lifecycle (#301)
autor: Jose Javier
fecha: 2026-12-08
---

# 014 · Equipos de técnicos dentro de un departamento

Issue: #326 · Parte de `identity` de la #301 (spec `lifecycle/015`, PR #317) · La revisa Ignacio

## Objetivo

El RF11 pide asignar una incidencia a un "departamento, equipo o técnico". Hoy `identity` no tiene equipos: un técnico solo pertenece a departamentos (spec `identity/011`). Por eso no se puede encargar una incidencia a una brigada de varios técnicos que trabajan juntos (deuda D-L4 de `lifecycle`).

Esta spec añade los equipos a `identity`:

- el `ADMIN` crea los equipos de cada departamento y elige sus miembros entre los técnicos de ese departamento;
- `lifecycle` pregunta a la fachada `UserDirectory` a qué departamento pertenece un equipo y quiénes son sus miembros, sin guardar copia (spec `lifecycle/015`, parte B);
- el operador ve los equipos de un departamento al asignar;
- el operador y el `ADMIN` ven los técnicos de un departamento (`GET /api/v1/departments/{id}/technicians`), que usan la pantalla de equipos y el formulario de asignar de la spec `lifecycle/015`;
- el técnico ve en su perfil (`GET /api/v1/users/me`) los ids de sus equipos activos, para que la pantalla de la spec `lifecycle/015` sepa si le muestra "Empezar" en una incidencia designada a su equipo.

La pantalla del `ADMIN` va en la spec `frontend/020`, en la misma PR.

## Origen de cada decisión

Cada decisión lleva su origen entre corchetes:

- **[Reglas del proyecto]:** `AGENTS.md` ("Bloques y propiedad" y "Convenciones"), ADR-0003 (módulos por dominio, API pública en el paquete raíz, referencias por id), ADR-0005 (Flyway, `ddl-auto: validate`), ADR-0008 (API) y las specs `identity/005`, `identity/006`, `identity/008`, `identity/009`, `identity/011` y `identity/012`.
- **[Apuntes]:** lo que ya citan los ADR y la spec `lifecycle/015` de los apuntes de la asignatura: la API modular con componentes por dominio (nivel 3 del C4, ADR-0003), y una sola fuente de verdad sin escritura doble ni consistencia eventual entre módulos de un mismo proceso.
- **[Revisión de Ignacio]:** su comentario en la #317 del 2026-12-08 y su revisión de esta spec en la #327 (2026-12-08 15:36): la deuda pasa a D-I7, el listado de técnicos de un departamento entra aquí y los miembros de todos los equipos se leen en una sola consulta. Y su revisión de los planes y de la decisión 11 en la #327 (2026-12-08 19:49): acepta `teamIds` con el supuesto de cuándo se pide `/users/me`, y el `AUDITOR` deja de ser condicional porque la #320 ya está en `develop`.
- **[Plan de lifecycle/015]:** al planificar la #317 salió que el técnico no puede saber si es miembro del equipo designado: los equipos de un departamento solo los ven `OPERATOR` y `ADMIN` (criterio 19) y `/users/me` no los trae. De ahí la decisión 11, que Ignacio acepta en la #327 (2026-12-08 19:49).

## Alcance

- Incluye:
  - Migración de `identity` con las tablas `teams` y `team_members`.
  - Gestión de equipos por el `ADMIN`: crear, renombrar, dar de baja, reactivar y fijar los miembros, con su auditoría (RF18).
  - `GET /api/v1/departments/{id}/teams` para `OPERATOR` y `ADMIN`, y `GET /api/v1/teams/{id}` para el `ADMIN`.
  - `GET /api/v1/departments/{id}/technicians` para `OPERATOR` y `ADMIN`: solo `id` y nombre de los técnicos activos del departamento (decisión 9). Lo consumen la pantalla de la spec `frontend/020` y la parte A de la spec `lifecycle/015` (#317).
  - El campo `teamIds` en `GET /api/v1/users/me`: los ids de los equipos activos del técnico (decisión 11). Lo consume la pantalla de la spec `lifecycle/015` (#317).
  - Dos métodos nuevos en la fachada `identity.UserDirectory`: `departmentOfTeam(teamId)` y `memberIdsOf(teamId)`.
  - Sacar a un técnico de los equipos de un departamento cuando el `ADMIN` le quita ese departamento, dentro de `TechnicianDepartmentService.setDepartments`, en la misma transacción y con su auditoría.
  - Dos equipos de ejemplo en el perfil `dev`.
  - Los tipos y la instantánea `docs/api/openapi.json`.
- Fuera de alcance:
  - Usar los equipos al asignar, avisar, empezar y aportar: es la parte B de la spec `lifecycle/015` (#317), y la regla de aportar, de la spec `incidents/011`.
  - Mover un equipo a otro departamento: se da de baja y se crea otro (ver Supuestos).
  - Borrar equipos de verdad, jefes de equipo, horarios o turnos.
  - Índices nuevos, salvo que una medición con la carga por SQL (`EXPLAIN ANALYZE`) los justifique (#301).
  - La pantalla: spec `frontend/020`.

## Decisiones

1. **El equipo es de `identity`.** [Reglas del proyecto] `identity` es dueño de los usuarios, los departamentos y la pertenencia de los técnicos (ADR-0003, bloque P1). [Apuntes] Componentes por dominio: la pertenencia de usuarios a grupos es del dominio de `identity`. [Revisión de Ignacio] Aceptado.
2. **Un equipo pertenece a un solo departamento, fijo.** Su nombre es único dentro del departamento sin distinguir mayúsculas: dos departamentos pueden tener una "Brigada 1". [Reglas del proyecto] Mismo criterio de nombres que la spec `identity/006` (`lower(name)`, sin espacios alrededor, hasta 100 caracteres).
3. **Baja lógica y reactivación.** [Reglas del proyecto] Como las categorías y los departamentos (specs `identity/004` y `identity/006`): un equipo de baja no se borra, conserva sus miembros, deja de salir para el operador y la fachada lo trata como inexistente. Al reactivarlo vuelve con sus miembros. Repetir una baja o un alta no da error.
4. **Los miembros son técnicos activos del departamento del equipo.** [Revisión de Ignacio] Un técnico puede estar en varios equipos, también de departamentos distintos si pertenece a los dos. Un equipo puede quedarse sin miembros (la spec `lifecycle/015` no deja asignarle nada en ese caso).
5. **Salir del departamento es salir de sus equipos, en la misma transacción.** [Revisión de Ignacio] Lo hace `TechnicianDepartmentService.setDepartments`, en su transacción, y el cambio va en el detalle de su entrada de auditoría `USER_DEPARTMENTS_CHANGED`. Así nunca queda un miembro que no sea del departamento. Si el técnico vuelve al departamento, no vuelve solo a sus equipos.
6. **La fachada pregunta, no copia.** [Apuntes] Una sola fuente de verdad: `lifecycle` guarda solo el id del equipo y pregunta los miembros cuando los necesita, sin escritura doble ni consistencia eventual. [Reglas del proyecto] Mismo estilo que `technicianIdsIn` (spec `identity/011`): no lee el usuario actual ni exige rol, y lanza si la consulta falla.
7. **Un departamento de baja apaga sus equipos sin tocarlos.** [Reglas del proyecto] Como la pertenencia de los técnicos a un departamento de baja (Q-3 de `identity/011`): la fachada y el listado del operador no los cuentan, y si el departamento se reactiva, vuelven. Dar de baja un departamento con equipos activos no se impide: a diferencia de las categorías (spec `identity/006`, criterio 12), un equipo no es el destino obligatorio de nada, y `lifecycle` ya trata un equipo de baja como un departamento de baja (spec `lifecycle/015`).
8. **Rutas.** [Revisión de Ignacio] El listado va bajo el departamento: `GET /api/v1/departments/{id}/teams`. [Reglas del proyecto] El alta también (`POST`), porque el equipo nace dentro de un departamento. El resto va sobre el equipo, `/api/v1/teams/{id}`, porque su id es único en toda la aplicación y el departamento no cambia (ADR-0008: recursos en plural, acciones con `:deactivate` y `:activate`, `201` con `Location`).
9. **El listado de técnicos de un departamento es de esta spec.** [Revisión de Ignacio] `GET /api/v1/departments/{id}/technicians` es código de `identity` y lo necesitan la pantalla de `frontend/020` y la parte A de `lifecycle/015` (#317): entra aquí para que esta PR no dependa del orden de la #317, que solo lo consume. Para `OPERATOR` y `ADMIN`, con solo `id` y nombre de los técnicos del departamento, si está activo, sin correos ni roles (mismo contenido que la decisión Q-1 de `lifecycle/015`). [Reglas del proyecto] Lee las tablas de `identity/011` sin migración, como `technicianIdsIn`. Usa el mismo DTO que los miembros de un equipo (`TechnicianSummary`): las dos listas tienen la misma forma.
10. **Los miembros de todos los equipos, en una sola consulta.** [Revisión de Ignacio] El listado de equipos de un departamento (criterio 13) hace un número fijo de consultas, sea cual sea el número de equipos: una para los equipos del departamento y otra para los miembros de todos ellos (`team_id in (...)`, con el nombre de cada técnico), que se reparten en memoria por equipo. Nunca una consulta por equipo (N+1). Sin índices nuevos: la consulta de miembros usa la clave de `team_members`, que empieza por `team_id`; solo si una medición con la carga por SQL (`EXPLAIN ANALYZE`) lo justifica.
11. **`/users/me` trae los equipos activos del técnico.** [Plan de lifecycle/015] `GET /api/v1/users/me` añade `teamIds`: los ids de los equipos de los que es miembro, ordenados, contando solo los que cuentan para la fachada (equipo activo de un departamento activo, y el técnico sigue en ese departamento: la misma regla que `memberIdsOf`, decisión 7). Lista vacía si no es técnico o no está en ninguno. El resto de la respuesta no cambia. La pantalla de la spec `lifecycle/015` lo usa para decidir si muestra "Empezar" en una incidencia designada a un equipo, igual que ya usa los `departments` de `/users/me` para ocultar el botón (spec `lifecycle/010`, decisión P-2); el servidor sigue siendo quien decide (403). [Reglas del proyecto] Mismo estilo que `departments` (spec `identity/011`, criterio 14): para quien no es técnico, lista vacía sin consultar. Con una sola consulta, sin N+1: los equipos del técnico salen de una unión de `team_members` con `teams`, `departments`, `users` y `user_departments`, sin leer cada equipo aparte. Solo ids, sin nombres: la pantalla solo compara el equipo designado con los del técnico. `POST /api/v1/auth/register`, que devuelve el mismo `UserResponse`, siempre crea un ciudadano, así que lo devuelve vacío. [Revisión de Ignacio] La app pide `/users/me` solo al arrancar y al iniciar sesión (`SessionProvider`): si el `ADMIN` mete a un técnico en un equipo, no ve "Empezar" hasta que recarga, igual que con los departamentos (`lifecycle/010`, P-2), y el servidor sigue decidiendo con 403 (ver Supuestos).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test: unitarios de los servicios y de la fachada, web de los controladores (códigos, ProblemDetail, 401 y 403) e integración con Testcontainers (`postgres:16`).

### Crear y renombrar (solo `ADMIN`)

1. Dado un `ADMIN` y un departamento activo, cuando hace `POST /api/v1/departments/{id}/teams` con un nombre nuevo, entonces responde 201 con `Location: /api/v1/teams/{teamId}` y el equipo activo, de ese departamento y sin miembros.
2. Dado un `ADMIN`, cuando hace `PATCH /api/v1/teams/{id}` con otro nombre, entonces responde 200 con el nombre nuevo. Sin `name` en el cuerpo, o con el mismo nombre, responde 200 y no cambia nada.
3. Dado un nombre que ya tiene otro equipo del mismo departamento, activo o de baja, aunque sea con otras mayúsculas o espacios alrededor, cuando se crea o se renombra, entonces responde 409 `TEAM_NAME_TAKEN` y no cambia nada. El mismo nombre en otro departamento sí se admite.
4. Dado un departamento de baja, cuando el `ADMIN` crea un equipo en él, entonces responde 422 `INVALID_DEPARTMENT` (el código de la spec `identity/006`) y no crea nada. Con un departamento que no existe, 404 `DEPARTMENT_NOT_FOUND`.
5. Dado un nombre vacío, solo con espacios o de más de 100 caracteres, cuando se crea o se renombra, entonces responde 422 `VALIDATION_ERROR` con el campo en `errors[]`.

### Baja y reactivación (solo `ADMIN`)

6. Dado un equipo activo, cuando el `ADMIN` hace `POST /api/v1/teams/{id}:deactivate`, entonces responde 200 con `active = false` y conserva sus miembros. Con `:activate` vuelve a estar activo con los mismos miembros. Repetir cualquiera de las dos responde 200 sin cambiar nada.
7. Dado un equipo de un departamento de baja, cuando el `ADMIN` lo reactiva, entonces responde 422 `INVALID_DEPARTMENT` y no cambia nada, como al reactivar una categoría (spec `identity/006`). Darlo de baja sí se puede.

### Miembros (solo `ADMIN`)

8. Dado un equipo de un departamento activo, cuando el `ADMIN` hace `PUT /api/v1/teams/{id}/members` con una lista de técnicos de ese departamento, entonces responde 200 con el equipo y sus miembros, que sustituyen a los anteriores. Una lista vacía lo deja sin miembros. Un id repetido cuenta una sola vez. Se puede hacer también con el equipo de baja, para dejarlo listo antes de reactivarlo.
9. Dado un id de la lista que no existe, no es `TECHNICIAN` o no tiene el departamento del equipo entre sus departamentos activos, cuando el `ADMIN` envía la lista, entonces responde 422 `INVALID_TEAM_MEMBER` y no cambia nada.
10. Dado un equipo de un departamento de baja, cuando el `ADMIN` fija sus miembros, entonces responde 422 `INVALID_DEPARTMENT` y no cambia nada.
11. Dado más de 50 ids, un id no positivo o `memberIds` nulo, entonces responde 422 `VALIDATION_ERROR`.
12. Dado que el `ADMIN` fija los miembros de un equipo mientras otro `ADMIN` le quita a uno de ellos el departamento, cuando terminan las dos peticiones, entonces ese técnico no queda en el equipo. La petición de miembros bloquea el equipo y después las filas de los técnicos elegidos, en orden de id, con el mismo bloqueo que ya usa `setDepartments` (`findForUpdateById`), así que una de las dos espera a la otra: o la de miembros ve que ya no es del departamento (422), o `setDepartments` lo saca después.

### Consulta

13. Dado un `OPERATOR` o un `ADMIN` y un departamento activo, cuando hace `GET /api/v1/departments/{id}/teams`, entonces responde 200 con los equipos activos del departamento, ordenados por nombre, cada uno con `id`, `departmentId`, `name`, `active` y sus miembros (`id` y `fullName`, ordenados por nombre). La respuesta no lleva correos ni roles. Los miembros de todos los equipos se leen en una sola consulta (decisión 10): con un departamento de tres equipos con miembros, el listado hace las mismas consultas SQL que con uno solo, y cada equipo recibe solo sus miembros.
14. Dado un departamento de baja, cuando el operador pide sus equipos, entonces responde 200 con la lista vacía, como el listado de técnicos (criterio 32). Con un departamento que no existe, 404 `DEPARTMENT_NOT_FOUND`.
15. Dado un `ADMIN`, cuando añade `includeInactive=true`, entonces recibe también los equipos de baja, con `active = false`, y los equipos del departamento aunque este esté de baja. Con ese parámetro y un rol que no es `ADMIN`, responde 403 `FORBIDDEN`, como en la spec `identity/006` (criterio 13).
16. Dado un `ADMIN`, cuando pide `GET /api/v1/teams/{id}`, entonces recibe el equipo, activo o de baja, con la misma forma. Con un id que no existe, 404 `TEAM_NOT_FOUND`. La pantalla lo pide al abrir el formulario de miembros, para no partir de una fila antigua (como `identity/011`, criterio 17).
17. Dado un id de equipo que no existe en `PATCH`, `PUT .../members`, `:deactivate` o `:activate`, entonces responde 404 `TEAM_NOT_FOUND`.
18. Leer equipos no deja auditoría.

### Permisos

19. Sin token, cualquier endpoint de equipos responde 401. Con un rol que no es `ADMIN`, los de gestión y `GET /api/v1/teams/{id}` responden 403 `FORBIDDEN`. El listado admite `OPERATOR` y `ADMIN`; `CITIZEN`, `TECHNICIAN` y `AUDITOR` reciben 403 (el `AUDITOR` solo lee la auditoría y no hereda permisos, ADR-0021). El rol se comprueba antes que el departamento o el equipo, así que un 403 nunca revela si existen. [Reglas del proyecto] Como acepta la spec `identity/005`, un `POST`, `PATCH` o `PUT` con un cuerpo no válido puede responder 422 antes que el 401 o el 403.

### Auditoría (spec `identity/008`)

20. Dado un cambio real de un equipo, cuando termina bien, entonces se publica `AuditableAction`, dentro de la transacción, con el `ADMIN` como actor, recurso `TEAM` y su id:
    - `TEAM_CREATED`: "Nombre: '<nombre>'. Departamento: <id>" (entre comillas simples, como en los catálogos).
    - `TEAM_UPDATED`: "Nombre: '<antes>' → '<después>'".
    - `TEAM_DEACTIVATED` y `TEAM_ACTIVATED`.
    - `TEAM_MEMBERS_CHANGED`: "Miembros: <ids antes> → <ids después>" (ids ordenados, o "ninguno").
21. Dado una acción que no cambia nada (renombrar con el mismo nombre, dar de baja un equipo ya de baja, fijar los mismos miembros) o que falla (401, 403, 404, 409 o 422), entonces no se publica nada.

### Quitar un departamento a un técnico (`setDepartments`)

22. Dado un técnico T de los departamentos A y B, miembro de los equipos E1 (de A, activo), E2 (de A, de baja) y E3 (de B), cuando el `ADMIN` le deja solo B con `PUT /api/v1/users/{T}/departments`, entonces T deja de ser miembro de E1 y E2, sigue en E3, y la respuesta no cambia de forma.
23. Dado ese cambio, entonces la entrada `USER_DEPARTMENTS_CHANGED` (spec `identity/011`, criterio 8) añade al detalle los equipos de los que sale: "Departamentos: A, B → B. Sale de los equipos: E1, E2" (ids). Si no sale de ningún equipo, el detalle es el de ahora.
24. Dado que algo falla después de sacarlo de los equipos (por ejemplo, al guardar los departamentos), cuando la transacción se deshace, entonces T sigue en E1 y E2 y no se audita nada: los dos cambios van en la misma transacción.
25. Dado que se quita un departamento a un técnico que no está en ningún equipo de él, o se le añaden departamentos, entonces `setDepartments` funciona como ahora.
26. Dado un departamento de baja entre las pertenencias del técnico, cuando el `ADMIN` fija sus departamentos, entonces sus equipos en ese departamento no se tocan, igual que esa pertenencia (`setDepartments` solo cambia las de departamentos activos, Q-3 de `identity/011`).

### Fachada para otros módulos

27. Dado un equipo activo de un departamento activo, cuando otro módulo llama a `departmentOfTeam(teamId)`, entonces devuelve el id del departamento. Con un equipo de baja, de un departamento de baja, inexistente o `null`, devuelve vacío.
28. Dado un equipo activo de un departamento activo con tres miembros, cuando se llama a `memberIdsOf(teamId)`, entonces devuelve sus tres ids. Con un equipo sin miembros, de baja, de un departamento de baja, inexistente o `null`, devuelve un conjunto vacío. Solo cuenta a los miembros que siguen siendo técnicos del departamento.
29. Dado que se llama fuera de una petición HTTP (desde un listener asíncrono), entonces funciona igual: no lee el usuario actual ni exige rol.
30. Dado que la base de datos falla, cuando se llama a cualquiera de los dos, entonces la excepción se propaga: nunca devuelve vacío por un error, para que `lifecycle` no confunda un fallo con "equipo sin miembros".

### Técnicos de un departamento (decisión 9)

31. Dado un `OPERATOR` o un `ADMIN` y un departamento activo A con técnicos, cuando llama a `GET /api/v1/departments/{A}/technicians`, entonces responde 200 con los técnicos de A, cada uno con solo `id` y `fullName`, ordenados por nombre. La respuesta no lleva correos, roles, fechas ni los demás departamentos del técnico. Un usuario de A que ya no es `TECHNICIAN` no sale.
32. Dado un departamento sin técnicos, entonces responde 200 con la lista vacía. Dado un departamento de baja, también 200 con la lista vacía: `identity` solo cuenta los departamentos activos (spec `identity/011`, Q-3), y a un departamento de baja no se puede asignar.
33. Dado un id de departamento que no existe, entonces responde 404 `DEPARTMENT_NOT_FOUND` con ProblemDetail.
34. Sin token, responde 401. Con `CITIZEN`, `TECHNICIAN` o `AUDITOR`, 403 `FORBIDDEN`. El rol se comprueba antes que el departamento: un 403 nunca revela si existe. Leer la lista no deja auditoría.
35. Tests: unitario del servicio (rol antes que el departamento, 404, lista vacía de un departamento de baja); web (200 sin `email` ni `role` en el JSON, 401, 403 y 404 con ProblemDetail); e integración con Testcontainers con datos reales: técnicos de dos departamentos, uno de baja, y un técnico de los dos, que sale en la lista del activo.

### Datos de ejemplo y general

36. Dado el perfil `dev`, cuando arranca, entonces existen dos equipos de ejemplo: "Brigada de alumbrado" (Alumbrado público: `tecnico@` y `tecnico3@`) y "Brigada de vía pública" (Vía pública: `tecnico@` y `tecnico7@`). Volver a arrancar no duplica nada.
37. Integración con Testcontainers: la migración pasa con `ddl-auto: validate`; la unicidad del nombre por departamento y sin mayúsculas la impone la base de datos; la fachada con datos reales (equipo activo, de baja, de un departamento de baja); el criterio 22 y el 24 con la transacción real; el criterio 12 con dos hilos; y el criterio 13 con varios equipos, contando las sentencias SQL con las estadísticas de Hibernate, activadas solo en ese test.
38. Después del cambio, `ModularityTests`, `OpenApiContractTest` (con la instantánea regenerada) y la suite completa pasan enteros (la suite completa la hace el CI al hacer push).

### Equipos del técnico en `/users/me` (decisión 11)

39. Dado un técnico miembro de dos equipos de su departamento, uno activo y otro de baja, cuando pide `GET /api/v1/users/me`, entonces `teamIds` trae solo el id del activo. Un equipo de un departamento de baja tampoco sale.
40. Dado un técnico que no está en ningún equipo, o un usuario con otro rol (`CITIZEN`, `OPERATOR`, `ADMIN`), entonces `teamIds` llega como lista vacía. Para quien no es técnico no se consulta nada; `POST /api/v1/auth/register` también lo devuelve vacío.
41. Dado un técnico miembro de un equipo de A, cuando el `ADMIN` le quita A con `setDepartments` (criterio 22), entonces su siguiente `GET /api/v1/users/me` ya no trae ese equipo.
42. Dado cualquier usuario, entonces el resto de `/users/me` (`id`, `email`, `fullName`, `role`, `createdAt` y `departments`) no cambia: mismos valores y mismo orden de `departments`. Los `teamIds` de un técnico salen de una sola consulta, sea cual sea el número de equipos.
43. Tests: unitario del servicio (lista vacía sin consultar para quien no es técnico; una sola llamada al repositorio para un técnico); web (`teamIds` en el JSON junto a los campos de siempre, con un técnico y con otro rol); e integración con Testcontainers con datos reales: el técnico en un equipo activo y en otro de baja (criterio 39), y el perfil después de `PUT /api/v1/users/{id}/departments` (criterio 41).

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/departments/{id}/teams` | OPERATOR, ADMIN (`includeInactive=true`: ADMIN) | `includeInactive` opcional | 200 `List<TeamResponse>`, por nombre | 401, 403 `FORBIDDEN`, 404 `DEPARTMENT_NOT_FOUND` |
| POST | `/api/v1/departments/{id}/teams` | ADMIN | `CreateTeamRequest` | 201 `TeamResponse` + `Location` | 401, 403, 404 `DEPARTMENT_NOT_FOUND`, 409 `TEAM_NAME_TAKEN`, 422 `INVALID_DEPARTMENT` o `VALIDATION_ERROR` |
| GET | `/api/v1/teams/{id}` | ADMIN | — | 200 `TeamResponse` (también de baja) | 401, 403, 404 `TEAM_NOT_FOUND` |
| PATCH | `/api/v1/teams/{id}` | ADMIN | `UpdateTeamRequest` | 200 `TeamResponse` | 401, 403, 404 `TEAM_NOT_FOUND`, 409 `TEAM_NAME_TAKEN`, 422 `VALIDATION_ERROR` |
| POST | `/api/v1/teams/{id}:deactivate` | ADMIN | — | 200 `TeamResponse` | 401, 403, 404 `TEAM_NOT_FOUND` |
| POST | `/api/v1/teams/{id}:activate` | ADMIN | — | 200 `TeamResponse` | 401, 403, 404 `TEAM_NOT_FOUND`, 422 `INVALID_DEPARTMENT` |
| PUT | `/api/v1/teams/{id}/members` | ADMIN | `TeamMembersRequest` | 200 `TeamResponse` | 401, 403, 404 `TEAM_NOT_FOUND`, 422 `INVALID_TEAM_MEMBER`, `INVALID_DEPARTMENT` o `VALIDATION_ERROR` |
| GET | `/api/v1/departments/{id}/technicians` | OPERATOR, ADMIN | — | 200 `List<TechnicianSummary>`, por nombre | 401, 403 `FORBIDDEN`, 404 `DEPARTMENT_NOT_FOUND` |
| PUT | `/api/v1/users/{id}/departments` | ADMIN | sin cambios | sin cambios | sin cambios: además saca al técnico de los equipos de los departamentos que pierde |
| GET | `/api/v1/users/me` | cualquier usuario con token | — | 200 `UserResponse` (gana `teamIds`) | 401 (sin cambios) |

```java
// identity/web
record TeamResponse(Long id, Long departmentId, String name, boolean active, List<TechnicianSummary> members) {}
record TechnicianSummary(Long id, String fullName) {}                        // miembros y técnicos del departamento, sin correo ni rol
record CreateTeamRequest(@NotBlank @Size(max = 100) String name) {}
record UpdateTeamRequest(@Size(min = 1, max = 100) String name) {}          // null: no cambia
record TeamMembersRequest(@NotNull @Size(max = 50) List<@NotNull @Positive Long> memberIds) {}

// identity/web: el usuario que ha iniciado sesión, con un campo más al final (decisión 11)
record UserResponse(Long id, String email, String fullName, String role, Instant createdAt,
                    List<DepartmentSummary> departments, List<Long> teamIds) {}
```

- Errores nuevos, que extienden `shared.DomainException`: `TeamNotFoundException` (404 `TEAM_NOT_FOUND`), `TeamNameTakenException` (409 `TEAM_NAME_TAKEN`) e `InvalidTeamMemberException` (422 `INVALID_TEAM_MEMBER`). Reutiliza `DepartmentNotFoundException` e `InvalidDepartmentException`.
- `TechnicianSummary` es el único DTO de técnico de esta spec: lo usan los miembros de `TeamResponse` y el listado de técnicos de un departamento (decisión 9). La spec `lifecycle/015` deja de definir `DepartmentTechnicianResponse` y consume este.
- `teamIds` es un campo nuevo de `UserResponse`: un cliente que no lo lee no se rompe. También lo devuelve `POST /api/v1/auth/register`, siempre vacío.
- `PUT` en los miembros porque la lista sustituye a la anterior y repetirla da el mismo resultado, como `/users/{id}/departments`.
- Los listados no se paginan, como `GET /api/v1/departments`: un departamento tiene pocos equipos y pocos técnicos, y los formularios los necesitan todos.
- El nombre se guarda sin espacios alrededor y se valida ya sin ellos.

Fachada pública, en el paquete raíz (amplía la de `identity/011`):

```java
public interface UserDirectory {
    // ... emailOf, departmentIdsOf y technicianIdsIn, sin cambios

    /**
     * El departamento del equipo, si el equipo existe y está activo y su departamento también (spec identity/014).
     * Vacío en cualquier otro caso o si el id es null. Si la consulta falla, lanza la excepción.
     */
    Optional<Long> departmentOfTeam(Long teamId);

    /**
     * Los ids de los miembros del equipo que siguen siendo técnicos de su departamento, si el equipo y el departamento
     * están activos (spec identity/014). Vacío si no tiene, si alguno de los dos está de baja, si no existe o si el id
     * es null. Si la consulta falla, lanza la excepción: nunca devuelve vacío por un error.
     */
    Set<Long> memberIdsOf(Long teamId);
}
```

## Eventos (ADR-0004)

- Publica: `AuditableAction` `TEAM_CREATED`, `TEAM_UPDATED`, `TEAM_DEACTIVATED`, `TEAM_ACTIVATED` y `TEAM_MEMBERS_CHANGED`, recurso `TEAM`; y `USER_DEPARTMENTS_CHANGED` con los equipos de los que sale el técnico en el detalle.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__identity_create_teams.sql` (con un instante posterior a las migraciones de las PR abiertas; se comprueba al escribir el plan):

```sql
create table teams (
    id            bigint generated by default as identity,
    department_id bigint       not null references departments (id),
    name          varchar(100) not null,
    active        boolean      not null default true,
    constraint teams_pkey primary key (id)
);

create unique index teams_department_name_key on teams (department_id, lower(name));

create table team_members (
    team_id bigint not null references teams (id),
    user_id bigint not null references users (id),
    constraint team_members_pkey primary key (team_id, user_id)
);
```

- [Reglas del proyecto] Las cuatro tablas son de `identity`, así que las claves ajenas están permitidas (ADR-0003). Sin `on delete`: equipos y departamentos no se borran (baja lógica).
- Sin índices aparte de las claves y la unicidad del nombre: el índice único empieza por `department_id` y sirve al listado por departamento, y la clave de `team_members` empieza por `team_id` y sirve a `memberIdsOf` y a la consulta única de los miembros de todos los equipos del listado (decisión 10).
- El listado de técnicos de un departamento no necesita migración: lee `users`, `departments` y `user_departments` (spec `identity/011`). Sacar a un técnico de sus equipos (criterio 22) filtra por `user_id` sobre una tabla de pocas filas; si una medición con la carga por SQL lo justifica, el índice llegará con ella (como en `identity/011`).
- Que cada miembro sea técnico del departamento no se puede expresar con una clave ajena: lo garantizan el servicio y `setDepartments` en la misma transacción (decisión 5) y el bloqueo del criterio 12.
- Datos de ejemplo del perfil `dev`: en `db/seed/afterMigrate.sql` (spec `identity/010`), con `on conflict do nothing`.

## Impacto en otros módulos

- **lifecycle (José, spec `lifecycle/015`, parte B, PR #317):** usa `departmentOfTeam` y `memberIdsOf` para validar el equipo al asignar, avisar a cada miembro, `:start` y la regla de aportar. Guarda solo `designated_team_id`. En sus tests, simula `UserDirectory` con `@MockitoBean`. El operador elige el equipo con `GET /api/v1/departments/{id}/teams`. La parte A ya no crea `GET /api/v1/departments/{id}/technicians`: lo consume de esta spec (decisión 9), así que la #317 depende de esta PR y no al revés. En el frontend, la pantalla de acciones del personal usa `teamIds` de `GET /api/v1/users/me` (decisión 11) para mostrar "Empezar" al técnico designado o a los miembros del equipo designado; el servidor sigue decidiendo con 403.
- **incidents (Fernando, spec `incidents/011`):** ninguno en esta spec. La regla de aportar con equipo se resuelve en `lifecycle/015`, pendiente de su respuesta.
- **search:** ninguno. Los equipos no cambian quién ve una incidencia (decisión Q-3 de `lifecycle/015`).
- **frontend (spec `frontend/020`, misma PR):** pantalla `/admin/teams`, tipos regenerados y los textos de las acciones de auditoría nuevas. Usa el listado de técnicos de esta spec, sin depender de la #317. Al regenerar los tipos, `User` (que es `Required<UserResponse>`) exige `teamIds`, así que los usuarios de ejemplo de los tests (`src/test/server.ts`) lo ganan vacío en esa misma PR; usarlo para el botón es de la #317.
- **`scripts/demo-data` y `scripts/volume-data`:** no cambian.
- **Nadie más:** `ModularityTests` no cambia de reglas.

## Supuestos

- `[CONFIRMADO]` Equipos en `identity` con baja lógica; `lifecycle` guarda solo el id y pregunta a la fachada; un equipo de baja se trata como un departamento de baja (Ignacio, #317, 2026-12-08).
- `[CONFIRMADO]` La parte de `identity` va en esta spec, con la pantalla en una spec de `frontend` que sigue `admin.css` y `LoadState` (Ignacio, #317, 2026-12-08).
- `[CONFIRMADO]` Sacar al técnico de sus equipos va dentro de `setDepartments`, en la misma transacción y con el cambio en la auditoría (Ignacio, #317, 2026-12-08).
- `[CONFIRMADO]` La fachada es `departmentOfTeam` y `memberIdsOf`, y el listado, `GET /api/v1/departments/{id}/teams` para `OPERATOR` y `ADMIN` (Ignacio, #317, 2026-12-08).
- `[CONFIRMADO]` La deuda de esta spec es la D-I7 (la D-I6 la usa la #320); `GET /api/v1/departments/{id}/technicians` entra en esta spec y la parte A de `lifecycle/015` solo lo consume; el listado lee los miembros de todos los equipos en una sola consulta (Ignacio, revisión de la #327, 2026-12-08).
- `[INFERIDO]` El departamento de un equipo no cambia: moverlo dejaría miembros que no son del departamento nuevo y asignaciones abiertas con otro departamento en `lifecycle`.
- `[INFERIDO]` Las rutas de la decisión 8 (alta y listado bajo el departamento; el resto, bajo `/teams/{id}`).
- `[INFERIDO]` La salida de los equipos va en el detalle de la misma entrada `USER_DEPARTMENTS_CHANGED`, sin una entrada `TEAM_MEMBERS_CHANGED` por cada equipo: es un único cambio del `ADMIN`. Para ver el historial completo de un equipo hay que mirar también las entradas del recurso `USER`.
- `[INFERIDO]` Un equipo de baja admite cambios de nombre y de miembros, para prepararlo antes de reactivarlo; el de un departamento de baja, solo el nombre y la baja.
- `[INFERIDO]` Dar de baja un departamento con equipos activos no se impide (decisión 7).
- `[INFERIDO]` El límite de 50 miembros por petición es holgado y evita peticiones sin límite.
- `[CONFIRMADO]` `GET /api/v1/users/me` trae `teamIds` con los equipos activos del técnico (decisión 11), para la pantalla de la #317, solo ids y con la misma regla que `memberIdsOf` (Ignacio, revisión de la #327, 2026-12-08 19:49).
- `[CONFIRMADO]` La app pide `/users/me` solo al arrancar y al iniciar sesión (`SessionProvider`): si el `ADMIN` mete a un técnico en un equipo, el técnico no ve "Empezar" hasta que recarga. Es lo mismo que ya pasa con los departamentos (`lifecycle/010`, P-2), y el servidor sigue decidiendo con 403 (Ignacio, revisión de la #327, 2026-12-08 19:49).
- `[CONFIRMADO]` El `AUDITOR` (#320, ya en `develop`) recibe 403 en los listados de equipos y de técnicos de un departamento, como cualquier rol sin permiso (Ignacio, revisión de la #327, 2026-12-08 19:49).
- `[INFERIDO]` `teamIds` cuenta los equipos con la misma regla que `memberIdsOf` (equipo y departamento activos, técnico del departamento), para que la pantalla y el servidor coincidan.
- `[INFERIDO]` El listado para el operador incluye los nombres de los miembros: ya los ve en el listado de técnicos de un departamento (decisión 9), y el formulario de asignar puede mostrar quién va en cada equipo.

## Deuda técnica

Se añade a `docs/specs/identity/deuda-tecnica.md` en la fase de build:

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con |
|---|---|---|---|---|---|
| D-I7 | Los miembros de un equipo se guardan sin control de versión: si dos `ADMIN` guardan a la vez los del mismo equipo, gana el último | Como D-I4: el bloqueo del equipo evita que se mezclen las dos listas, y el formulario parte de los miembros actuales al abrirse (criterio 16) | Uno de los dos cambios se pierde sin aviso | Haya más administradores o se despliegue en AWS | `ETag` o versión en `GET /teams/{id}` y `PUT /teams/{id}/members` con `If-Match`, y 412 si ha cambiado, junto con D-I4 |
| D-I8 | `team_members` no tiene índice que empiece por `user_id` (añadida en la revisión del código) | No se añaden índices sin medir (decisión 10) | `GET /users/me` de los técnicos se vuelve lento con muchos equipos | Al medir con los datos de volumen | Índice sobre `team_members (user_id)` si la medición lo justifica |

## Preguntas abiertas

Ninguna.
