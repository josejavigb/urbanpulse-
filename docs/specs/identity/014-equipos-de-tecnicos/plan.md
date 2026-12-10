# Plan · 014 · Equipos de técnicos dentro de un departamento

Spec: [spec.md](spec.md) · Pantalla: [frontend/020](../../frontend/020-equipos-de-tecnicos/plan.md), en la misma PR, después de este plan.

Todo es de `identity` (P1). Ningún paso toca código de otro bloque. En cada paso se escribe primero el test (rojo) y después el código mínimo que lo pone en verde. Las rutas de Java son relativas a `src/main/java/com/urbanpulse/backend/` y `src/test/java/com/urbanpulse/backend/`.

## Pasos

### 1. Técnicos de un departamento (criterios 31 a 35)

Va primero porque no necesita migración y es lo que espera la parte A de `lifecycle/015` (#317).

- Ficheros:
  - `identity/domain/UserDepartmentRepository.java`: consulta de los técnicos de un departamento activo (`id` y `fullName`), con la misma unión que `findUserIdsInActiveDepartment` (solo `TECHNICIAN` y departamento activo), ordenada por `fullName` e `id`. Devuelve un record de dominio `identity/domain/TechnicianName.java` (`id`, `fullName`).
  - `identity/admin/StaffQueryService.java`: `departmentTechnicians(departmentId)`: `requireAnyRole(OPERATOR, ADMIN)` antes de nada; 404 `DEPARTMENT_NOT_FOUND` si el departamento no existe; lista vacía si está de baja (la consulta ya lo filtra).
  - `identity/web/TechnicianSummary.java` (record `id`, `fullName`, con `from(TechnicianName)`).
  - `identity/web/DepartmentController.java`: `GET /api/v1/departments/{id}/technicians`, sin `@SecurityRequirements` (pide token).
- Test que lo demuestra (primero):
  - `identity/admin/StaffQueryServiceTest`: el rol se comprueba antes que el departamento (con el repositorio sin tocar), 404, lista vacía de un departamento de baja y orden por nombre (criterios 31 a 34).
  - `identity/web/DepartmentControllerTest`: 200 con solo `id` y `fullName` (sin `email` ni `role` en el JSON), 401, 403 `FORBIDDEN` para `CITIZEN`, `TECHNICIAN` y `AUDITOR` y 404 con ProblemDetail (criterios 31, 33 y 34).
  - `identity/DepartmentTechniciansIntegrationTest` (Testcontainers, nuevo): técnicos de dos departamentos, uno de baja (lista vacía); un técnico de los dos sale en el activo; un operador con fila de pertenencia no sale; y no se escribe nada en `audit_logs` (criterios 31, 32, 34 y 35).
- Verificar: `./mvnw -Dtest='StaffQueryServiceTest,DepartmentControllerTest,DepartmentTechniciansIntegrationTest' test`
- [x] Hecho

### 2. Tablas y entidades de equipos (criterios 3 y 37, datos)

- Ficheros:
  - `src/main/resources/db/migration/V202612081600__identity_create_teams.sql`: `teams`, `team_members` y el índice único `teams_department_name_key`, tal como están en la spec. El instante es posterior a la última migración de `develop` y de las PR abiertas (`V202612072000__identity_allow_auditor_role.sql`, de la #320); se vuelve a comprobar antes de cada push.
  - `identity/domain/Team.java` (entidad: `departmentId`, `name`, `active`; `rename`, `deactivate`, `activate`), `TeamRepository.java` (con `findForUpdateById`, `PESSIMISTIC_WRITE`, como `UserRepository`), `TeamMember.java` con `TeamMemberId.java` (clave compuesta, como `UserDepartment`) y `TeamMemberRepository.java`, con:
    - los miembros de **varios** equipos en una sola consulta (`team_id in :teamIds`, con `fullName` de `users`, ordenados por equipo y nombre), que usa el listado (decisión 10);
    - los ids de los miembros de un equipo activo de un departamento activo que siguen siendo técnicos de ese departamento (unión con `teams`, `departments`, `users` y `user_departments`), para la fachada;
    - borrar las filas de un usuario en los equipos de unos departamentos, para `setDepartments`;
    - borrar y guardar los miembros de un equipo.
  - `TeamRepository`: los equipos de un departamento por nombre (activos, o todos), y si existe otro con el mismo `lower(name)` en el departamento.
- Test que lo demuestra (primero): `identity/domain/TeamRepositoryIntegrationTest` (Testcontainers, `@Transactional`):
  - la migración pasa con `ddl-auto: validate` (arranca el contexto);
  - el índice único rechaza "Brigada 1" y " brigada 1" en el mismo departamento y admite "Brigada 1" en otro (criterio 3, lo impone la base de datos);
  - la clave de `team_members` impide el mismo miembro dos veces;
  - la consulta de miembros de varios equipos devuelve los de cada uno con su nombre;
  - la de la fachada excluye a quien ya no es técnico del departamento, el equipo de baja y el de un departamento de baja.
- Verificar: `./mvnw -Dtest='TeamRepositoryIntegrationTest,UserDepartmentRepositoryIntegrationTest' test`
- [x] Hecho

### 3. Fachada `departmentOfTeam` y `memberIdsOf` (criterios 27 a 30)

- Ficheros:
  - `identity/UserDirectory.java`: los dos métodos, con el javadoc de la spec.
  - `identity/auth/DatabaseUserDirectory.java`: su implementación con los repositorios del paso 2. Con `null` devuelve vacío sin consultar; si la consulta falla, deja pasar la excepción.
- Test que lo demuestra (primero):
  - `identity/auth/DatabaseUserDirectoryIntegrationTest`: equipo activo con tres miembros (sus tres ids y su departamento), sin miembros, de baja, de un departamento de baja, inexistente y `null`; un miembro al que se le quitó el departamento por SQL no cuenta (criterios 27 y 28). Se llama desde un hilo sin contexto web, como el test de `emailOf` (criterio 29).
  - `identity/auth/DatabaseUserDirectoryTest` (unitario, con el repositorio simulado que lanza): la excepción llega al llamante en los dos métodos (criterio 30).
  - `identity/UserDirectoryMockedIntegrationTest`: la aplicación sigue arrancando con `UserDirectory` simulado.
- Verificar: `./mvnw -Dtest='DatabaseUserDirectory*Test,UserDirectoryMockedIntegrationTest,ModularityTests' test`
- [x] Hecho

### 4. Crear y renombrar equipos (criterios 1 a 5, 20 y 21)

- Ficheros:
  - `identity/catalog/TeamAdminService.java` (nuevo): `createTeam(departmentId, name)` y `renameTeam(teamId, name)`. `requireAnyRole(ADMIN)` antes de nada; nombre recortado; 404 `DEPARTMENT_NOT_FOUND` o 422 `INVALID_DEPARTMENT` (las excepciones que ya existen); 409 si el nombre ya está en el departamento, activo o de baja; `null` o el mismo nombre no cambian nada. Publica `TEAM_CREATED` ("Nombre: '<nombre>'. Departamento: <id>") y `TEAM_UPDATED` ("Nombre: '<antes>' → '<después>'") dentro de la transacción y solo si cambia algo.
  - `identity/TeamNotFoundException.java` (404 `TEAM_NOT_FOUND`) y `identity/TeamNameTakenException.java` (409 `TEAM_NAME_TAKEN`), que extienden `shared.DomainException`, en el paquete raíz como `DepartmentNameTakenException`.
  - El índice único es la última defensa: una `DataIntegrityViolationException` de esa restricción se traduce a `TeamNameTakenException` con `saveOrThrow` de `CatalogAdminService`, que pasa de privado a visible en el paquete `catalog` para no duplicarlo, sin cambiar lo que hace (Ignacio, revisión de la #327, 2026-12-08 19:49). Los dos servicios de equipos van en `identity/catalog/`, junto a los departamentos, por eso; y así reutilizan también el bloqueo del departamento (`DepartmentRepository.findForUpdateById`) al crear, para que no se dé de baja a la vez.
- Test que lo demuestra (primero): `identity/catalog/TeamAdminServiceTest` (unitario, con los repositorios y `CurrentUserService` simulados): alta en departamento activo, de baja (422) e inexistente (404); nombre repetido con otras mayúsculas y espacios (409) en el mismo departamento y admitido en otro; renombrar con `null` y con el mismo nombre sin cambios ni evento; 403 antes de leer nada; y los dos `AuditableAction` con su detalle, o ninguno si falla o no cambia (criterios 1 a 4, 20 y 21).
- Verificar: `./mvnw -Dtest=TeamAdminServiceTest test`
- [x] Hecho

### 5. Baja y reactivación (criterios 6, 7, 20 y 21)

- Ficheros: `TeamAdminService.java`: `deactivateTeam(teamId)` y `activateTeam(teamId)`. Repetir no cambia nada ni publica; reactivar con el departamento de baja da 422 `INVALID_DEPARTMENT`; dar de baja se puede siempre. Los miembros no se tocan. `TEAM_DEACTIVATED` y `TEAM_ACTIVATED`.
- Test que lo demuestra (primero): `TeamAdminServiceTest`: baja y alta conservan los miembros, repetir sin evento, 422 al reactivar con el departamento de baja, 404 `TEAM_NOT_FOUND` (criterios 6, 7 y 17).
- Verificar: `./mvnw -Dtest=TeamAdminServiceTest test`
- [x] Hecho

### 6. Fijar los miembros, con su bloqueo (criterios 8 a 12, 20 y 21)

- Ficheros:
  - `TeamAdminService.java`: `setMembers(teamId, memberIds)`. Orden: rol; equipo con `TeamRepository.findForUpdateById` (404); departamento del equipo de baja → 422 `INVALID_DEPARTMENT`; ids sin repetir y ordenados; cada técnico con `UserRepository.findForUpdateById`, **en orden de id** (el mismo bloqueo que `setDepartments`), y comprobación de que es `TECHNICIAN` con el departamento del equipo entre los activos (`UserDepartmentRepository.findActiveDepartmentIds`), si no 422; sustituir las filas; `TEAM_MEMBERS_CHANGED` ("Miembros: <ids antes> → <ids después>", ordenados, o "ninguno") solo si el conjunto cambia. Vale también con el equipo de baja.
  - `identity/InvalidTeamMemberException.java` (422 `INVALID_TEAM_MEMBER`).
- Test que lo demuestra (primero):
  - `TeamAdminServiceTest`: sustituir, lista vacía, ids repetidos, equipo de baja, id inexistente, no técnico o de otro departamento (422 sin cambios), departamento de baja (422), los mismos miembros sin evento, y el orden de bloqueo por id (con `InOrder` de Mockito) (criterios 8 a 10, 12, 20 y 21).
  - `identity/TeamMembersConcurrencyIntegrationTest` (Testcontainers, nuevo, dos hilos con `CountDownLatch`): un hilo fija los miembros de un equipo con T mientras otro le quita a T el departamento con `setDepartments`. Al terminar los dos, T no está en el equipo, en los dos órdenes de llegada (criterio 12). En este paso entra el orden en que `setDepartments` llega primero (la petición de miembros da 422); el otro, en que `setDepartments` saca a T después, necesita la salida de los equipos y entra en el paso 9.
- Verificar: `./mvnw -Dtest='TeamAdminServiceTest,TeamMembersConcurrencyIntegrationTest' test`
- [x] Hecho

### 7. Consultar equipos, con los miembros en una sola consulta (criterios 13 a 16 y 18)

- Ficheros:
  - `identity/catalog/TeamQueryService.java` (nuevo): `departmentTeams(departmentId, includeInactive)`: `requireAnyRole(OPERATOR, ADMIN)`; con `includeInactive`, además `requireAnyRole(ADMIN)`; 404 si el departamento no existe; sin `includeInactive` y con el departamento de baja, lista vacía. Lee los equipos (una consulta) y los miembros de **todos** ellos con la consulta del paso 2 (una sola, solo si hay equipos), y los reparte en memoria por `teamId`. `team(teamId)`: solo `ADMIN`, activo o de baja, 404 `TEAM_NOT_FOUND`. Devuelve un record `TeamView(Team, List<TechnicianName>)`. No publica nada.
- Test que lo demuestra (primero):
  - `identity/catalog/TeamQueryServiceTest` (unitario): con tres equipos, el repositorio de miembros se llama **una vez** con los tres ids y cada equipo recibe solo los suyos; sin equipos, no se llama; orden por nombre; departamento de baja sin `includeInactive`, vacío; `includeInactive` con `OPERATOR`, 403; 404 de departamento y de equipo; ningún evento (criterios 13 a 16 y 18).
  - `identity/TeamQueryIntegrationTest` (Testcontainers, nuevo, con `spring.jpa.properties.hibernate.generate_statistics=true` solo en esta clase, por `@TestPropertySource`): se cuentan las sentencias con `Statistics.getPrepareStatementCount()` al listar un departamento con un equipo y con tres equipos con miembros; el número es el mismo y cada equipo trae sus miembros (criterios 13 y 37).
- Verificar: `./mvnw -Dtest='TeamQueryServiceTest,TeamQueryIntegrationTest' test`
- [x] Hecho

### 8. Endpoints de equipos (criterios 1 a 19)

- Ficheros:
  - `identity/web/TeamController.java` (nuevo): `GET`, `PATCH /api/v1/teams/{id}`, `POST /api/v1/teams/{id}:deactivate` y `:activate`, y `PUT /api/v1/teams/{id}/members`.
  - `identity/web/DepartmentController.java`: `GET` y `POST /api/v1/departments/{id}/teams` (201 con `Location: /api/v1/teams/{teamId}`, construida desde la raíz y no desde la petición actual, porque cuelga de otra ruta).
  - `identity/web/TeamResponse.java`, `CreateTeamRequest.java`, `UpdateTeamRequest.java` y `TeamMembersRequest.java` (records de la spec; `TeamResponse` usa `TechnicianSummary` del paso 1).
- Test que lo demuestra (primero):
  - `identity/web/TeamControllerTest` y `DepartmentControllerTest` (web, con los servicios simulados): 201 con `Location`, 200 de cada acción, 409, 404, 422 `INVALID_DEPARTMENT`, `INVALID_TEAM_MEMBER` y `VALIDATION_ERROR` (nombre vacío, de espacios o de más de 100; más de 50 ids, id no positivo, `memberIds` nulo), 401 y 403, todo con ProblemDetail; el JSON sin `email` ni `role` (criterios 1 a 17 y 19).
  - `identity/TeamsApiIntegrationTest` (Testcontainers, nuevo, con tokens reales): crear, renombrar, fijar miembros, dar de baja y reactivar de punta a punta, con una fila en `audit_logs` por cada acción y ninguna por las lecturas o los fallos; el `OPERATOR` lista los equipos activos y recibe 403 en la gestión, en `GET /teams/{id}` y con `includeInactive`; `CITIZEN`, `TECHNICIAN` y `AUDITOR`, 403 en el listado de equipos y en el de técnicos de un departamento (criterios 18 a 21 y 34; la #320 ya está en `develop`).
- Verificar: `./mvnw -Dtest='TeamControllerTest,DepartmentControllerTest,TeamsApiIntegrationTest' test`
- [x] Hecho

### 9. `setDepartments` saca al técnico de los equipos (criterios 22 a 26)

- Ficheros: `identity/admin/TechnicianDepartmentService.java`. Dentro de la misma transacción y después del bloqueo del técnico: si pierde departamentos activos, lee los equipos de esos departamentos de los que es miembro (activos o de baja), borra esas filas con la consulta del paso 2 y añade al detalle de `USER_DEPARTMENTS_CHANGED` ". Sale de los equipos: <ids>" (ordenados). Sin equipos, el detalle es el de ahora. Las pertenencias a departamentos de baja no se tocan, así que sus equipos tampoco. La respuesta no cambia.
- Test que lo demuestra (primero):
  - `identity/admin/TechnicianDepartmentServiceTest`: el borrado de las filas de los equipos de A y el detalle con "Sale de los equipos"; sin equipos, el detalle de siempre; añadir departamentos no borra nada (criterios 22, 23 y 25).
  - `identity/TeamMembersConcurrencyIntegrationTest`: el segundo orden del criterio 12 (la petición de miembros llega primero y `setDepartments` saca a T después), que depende de este paso.
  - `identity/TechnicianDepartmentsIntegrationTest` (Testcontainers): el caso T, A, B, E1, E2 y E3 de la spec (criterio 22); la fila de `audit_logs` con el detalle (criterio 23); un departamento de baja entre sus pertenencias conserva sus equipos (criterio 26); y la vuelta atrás: con `@MockitoSpyBean` sobre `UserDepartmentRepository`, `saveAll` lanza después de sacarlo de los equipos, y T sigue en E1 y E2 sin auditoría (criterio 24).
- Verificar: `./mvnw -Dtest='TechnicianDepartment*Test,TeamMembersConcurrencyIntegrationTest' test`
- [x] Hecho

### 10. Equipos del técnico en `/users/me` (decisión 11, criterios 39 a 43)

Va después del paso 9 porque el criterio 41 usa `setDepartments` ya con la salida de los equipos.

- Ficheros:
  - `identity/domain/TeamMemberRepository.java`: una consulta más, `findActiveTeamIdsOf(userId)`, que devuelve los ids de los equipos del usuario en **una sola sentencia**: unión de `team_members` con `teams` (activo), `departments` (activo), `users` (`TECHNICIAN`) y `user_departments` (el técnico sigue en el departamento del equipo), ordenados por id. La misma regla que la consulta de la fachada del paso 2, pero por usuario en lugar de por equipo.
  - `identity/admin/StaffQueryService.java`: `teamIdsOf(User user)`, junto a `departmentsOf(user)`: para quien no es `TECHNICIAN`, lista vacía sin consultar; para un técnico, la consulta anterior.
  - `identity/web/UserResponse.java`: gana `List<Long> teamIds` al final, y `from(user, departments, teamIds)`. `UserController.me()` lo rellena con `staff.teamIdsOf(user)`; `AuthController` (registro, siempre ciudadano) pasa `List.of()`.
  - `docs/api/openapi.json`, regenerado en este paso: añade `teamIds` a `UserResponse` y, como no se había regenerado antes, las rutas y los esquemas de los pasos 1 a 8. Los métodos de `TeamController` y los nuevos de `DepartmentController` llevan nombres propios (`getTeam`, `updateTeam`, `departmentTeams`…) para que springdoc no renumere los `operationId` de las rutas de departamentos y categorías que ya existían (`get` → `get_1`).
- Test que lo demuestra (primero):
  - `identity/admin/StaffQueryServiceTest`: `teamIdsOf` de un `OPERATOR`, un `CITIZEN` y un `ADMIN` es vacío sin tocar el repositorio; de un técnico, una sola llamada a `findActiveTeamIdsOf` y su resultado tal cual (criterios 40 y 42).
  - `identity/web/UserControllerTest`: `/users/me` de un técnico trae `teamIds` junto a `id`, `email`, `fullName`, `role`, `createdAt` y `departments` con los valores de siempre; de otro rol, `teamIds` vacío (criterios 40 y 42).
  - `identity/web/AuthControllerTest`: la respuesta del registro trae `teamIds` vacío (criterio 40).
  - `identity/domain/TeamRepositoryIntegrationTest`: `findActiveTeamIdsOf` con un técnico en un equipo activo, en uno de baja y en uno de un departamento de baja devuelve solo el primero; con un usuario sin equipos, vacío (criterio 39).
  - `identity/TechnicianDepartmentsIntegrationTest` (Testcontainers, con tokens reales): `GET /api/v1/users/me` del técnico antes y después de que el `ADMIN` le quite el departamento con `PUT /api/v1/users/{id}/departments`: el equipo sale y deja de salir, y `departments` es el de siempre (criterios 39, 41 y 42).
  - `OpenApiContractTest`, con la instantánea regenerada.
- Verificar: `./mvnw -Dtest='StaffQueryServiceTest,UserControllerTest,AuthControllerTest,TeamRepositoryIntegrationTest,TechnicianDepartmentsIntegrationTest' test`, después `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y `./mvnw -Dtest=OpenApiContractTest test`.
- [x] Hecho

### 11. Equipos de ejemplo del perfil `dev` (criterio 36)

- Ficheros: `src/main/resources/db/seed/afterMigrate.sql`: "Brigada de alumbrado" (Alumbrado público: `tecnico@` y `tecnico3@`) y "Brigada de vía pública" (Vía pública: `tecnico@` y `tecnico7@`), por nombre de departamento y correo, no por id, con `on conflict do nothing` (el índice único sobre `lower(name)` hace de clave del conflicto). `docs/development.md`: los dos equipos.
- Test que lo demuestra (primero): `identity/DevSeedIntegrationTest`: existen los dos equipos con sus miembros, cada miembro es técnico del departamento del equipo, y aplicar el seed dos veces no duplica nada.
- Verificar: `./mvnw -Dtest=DevSeedIntegrationTest test`
- [x] Hecho

### 12. Contrato, documentación, deuda y cierre (criterio 38)

- Ficheros:
  - `docs/api/openapi.json`, regenerado: solo añade las rutas de equipos, `GET /departments/{id}/technicians`, sus esquemas y el `teamIds` de `UserResponse` (que ya dejó el paso 10).
  - `AGENTS.md`, "Estado de implantación" → "Directorio de usuarios": `departmentOfTeam` y `memberIdsOf`, el listado de técnicos de un departamento y `teamIds` en `/users/me`, para quien haga la parte B de `lifecycle/015`.
  - `docs/specs/identity/deuda-tecnica.md`: la fila D-I7 de la spec, con Origen "Spec identity/014; revisión de la PR #327" y Estado "Abierta". Se vuelve a comprobar que D-I7 sigue libre en `develop` y en las ramas abiertas.
  - `CHANGELOG.md`: entrada en `[Unreleased]` → Added (equipos, el listado de técnicos y la pantalla).
  - La spec a `estado: implementada` al terminar la pantalla.
- Test que lo demuestra: `OpenApiContractTest` y `ModularityTests`; y la suite entera, que la hace el CI al hacer push.
- Verificar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y `./mvnw -Dtest='OpenApiContractTest,ModularityTests' test`. La suite completa la hace el CI.
- [x] Hecho

## Verificación final

- [ ] La suite completa en verde en el CI (pega aquí el enlace al run)
- [x] Cada criterio de aceptación tiene su test (comprobado con `spec-verifier`):
  - Criterios 1 a 5 → `TeamAdminServiceTest`, `TeamControllerTest`, `DepartmentControllerTest`, `TeamRepositoryIntegrationTest` (unicidad)
  - Criterios 6 y 7 → `TeamAdminServiceTest`, `TeamControllerTest`, `TeamsApiIntegrationTest`
  - Criterios 8 a 11 → `TeamAdminServiceTest`, `TeamControllerTest`
  - Criterio 12 → `TeamAdminServiceTest` (orden de bloqueo), `TeamMembersConcurrencyIntegrationTest`
  - Criterio 13 → `TeamQueryServiceTest` (una llamada con todos los equipos), `TeamQueryIntegrationTest` (mismas sentencias con uno y con tres equipos)
  - Criterios 14 a 18 → `TeamQueryServiceTest`, `TeamControllerTest`, `DepartmentControllerTest`, `TeamsApiIntegrationTest`
  - Criterio 19 → `TeamControllerTest`, `DepartmentControllerTest`, `TeamsApiIntegrationTest`
  - Criterios 20 y 21 → `TeamAdminServiceTest`, `TeamsApiIntegrationTest`
  - Criterios 22 a 26 → `TechnicianDepartmentServiceTest`, `TechnicianDepartmentsIntegrationTest`
  - Criterios 27 a 30 → `DatabaseUserDirectoryIntegrationTest`, `DatabaseUserDirectoryTest`
  - Criterios 31 a 35 → `StaffQueryServiceTest`, `DepartmentControllerTest`, `DepartmentTechniciansIntegrationTest`
  - Criterio 36 → `DevSeedIntegrationTest`
  - Criterio 37 → `TeamRepositoryIntegrationTest`, `DatabaseUserDirectoryIntegrationTest`, `TechnicianDepartmentsIntegrationTest`, `TeamMembersConcurrencyIntegrationTest`, `TeamQueryIntegrationTest`
  - Criterio 38 → `ModularityTests`, `OpenApiContractTest` y la suite completa en el CI
  - Criterios 39 a 43 → `StaffQueryServiceTest`, `UserControllerTest`, `AuthControllerTest`, `TeamRepositoryIntegrationTest`, `TechnicianDepartmentsIntegrationTest`
- [x] `docs/api/openapi.json` regenerado
- [x] `workspace.dsl` y ADR: no cambia la estructura (todo dentro de `identity`)

## ¿Qué haría fallar esto?

- La migración choca con otra del mismo instante o anterior a una ya integrada en otra rama → Flyway falla al arrancar. Se ve en los tests de integración; se comprueba la última migración de `develop` y de las PR abiertas antes de cada push y se cambia el instante.
- La #317 crea también `GET /departments/{id}/technicians` → dos `@GetMapping` iguales y la aplicación no arranca. La spec `lifecycle/015` ya lo quita de su alcance (PR #317); lo detectaría cualquier test de integración al fusionar.
- Interbloqueo entre `setMembers` y `setDepartments` → `setMembers` bloquea el equipo y después los técnicos por id; `setDepartments` solo bloquea a un técnico y borra filas de `team_members`, sin bloquear equipos, así que no hay un ciclo de esperas. Lo comprueba `TeamMembersConcurrencyIntegrationTest`, con un tiempo máximo para no colgar el CI.
- El listado vuelve a hacer una consulta por equipo (por ejemplo, con una relación perezosa) → `TeamQueryIntegrationTest` cuenta las sentencias y falla.
- Las estadísticas de Hibernate se activan para toda la suite → solo van en el `@TestPropertySource` de `TeamQueryIntegrationTest` (crea su propio contexto, a cambio de unos segundos más en el CI).
- `DevSeedIntegrationTest` depende de los nombres de los departamentos y de los correos de los técnicos de ejemplo → si alguien los cambia, el seed no los encuentra. Se ve en ese test.
- `teamIds` en `/users/me` hace una consulta por equipo, o no coincide con `memberIdsOf` (por ejemplo, cuenta un equipo de un departamento de baja) → la pantalla de la #317 mostraría "Empezar" a quien el servidor le da 403. Lo cubren el test unitario (una sola llamada) y `TeamRepositoryIntegrationTest`, con los mismos casos que la consulta de la fachada.
- Los tipos regenerados hacen obligatorio `teamIds` en `User` del frontend (`Required<UserResponse>`) → los usuarios de ejemplo de los tests no compilan. Lo resuelve el paso 1 del plan de `frontend/020`, en esta misma PR.
- El detalle de `USER_DEPARTMENTS_CHANGED` cambia y algún test de `identity/011` compara el texto entero → se ajusta solo el caso con equipos; sin equipos el detalle es idéntico (criterio 23).

## Riesgos y notas

- Docker hace falta para los tests de integración. Si no hay Docker en local, el CI es la evidencia.
- Sin índices nuevos: ni para `team_members.user_id` (paso 9) ni para nada más, salvo una medición con la carga por SQL (`EXPLAIN ANALYZE`).
- La #320 (rol `AUDITOR`) ya está en `develop`: los tests de 403 del listado de equipos y del de técnicos incluyen el `AUDITOR`.
- `TechnicianSummary` lo comparten los miembros de un equipo y el listado de técnicos; la #317 lo consumirá con los tipos generados.
