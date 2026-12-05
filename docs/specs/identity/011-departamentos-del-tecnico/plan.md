# Plan · 011 · Departamentos de cada técnico

Spec: [spec.md](spec.md) · Pantallas: [frontend/016](../../frontend/016-departamentos-de-los-tecnicos/plan.md), en la misma PR, después de este plan.

Todo es de `identity` (P1). Ningún paso toca código de otro bloque.

## Pasos

### 1. Tabla y entidad de pertenencias (criterios de datos)

- Ficheros:
  - `src/main/resources/db/migration/V202612031200__identity_create_user_departments.sql`: la tabla `user_departments` de la spec, con su clave primaria compuesta y sus claves ajenas. Sin índice por departamento, que se quitó en la revisión de la PR #280 porque no estaba medido.
  - `identity/domain/UserDepartment.java` (entidad con clave compuesta `UserDepartmentId`) y `identity/domain/UserDepartmentRepository.java`, con:
    - los ids de los departamentos **activos** de un usuario (unión con `departments`);
    - los ids de los técnicos de un departamento activo (unión con `users` y `departments`, solo `TECHNICIAN`);
    - borrar y guardar las pertenencias de un usuario.
- Test que lo demuestra: `UserDepartmentRepositoryIntegrationTest` (Testcontainers):
  - un técnico con dos departamentos activos y uno inactivo devuelve solo los dos activos (criterios 1 y 3);
  - un departamento con tres técnicos y un operador con fila de pertenencia devuelve solo los tres técnicos; uno inactivo, ninguno (criterio 4);
  - la clave primaria impide la misma pertenencia dos veces.
- Verificar: `./mvnw -Dtest='UserDepartmentRepositoryIntegrationTest,UserRepositoryIntegrationTest' test`
- [x] Hecho: 6 tests nuevos en verde. El test se deshace al terminar (`@Transactional`), porque `DepartmentRepositoryIntegrationTest` cuenta los departamentos activos de la base de datos compartida

### 2. Fachada para otros módulos (criterios 1 a 6)

- Ficheros:
  - `identity/UserDirectory.java`: los dos métodos nuevos, con su javadoc.
  - `identity/auth/DatabaseUserDirectory.java`: su implementación con el repositorio del paso 1. Con id `null` devuelve vacío sin consultar. Si la consulta falla, deja pasar la excepción.
- Test que lo demuestra:
  - `DatabaseUserDirectoryIntegrationTest`: los casos de los criterios 1 a 4, incluidos el usuario que no es técnico, el id inexistente y `null`;
  - el criterio 5 (sin petición HTTP ni rol): se llama desde un hilo sin contexto web, como ya hace el test de `emailOf`;
  - criterio 6: `DatabaseUserDirectoryTest` (unitario, con el repositorio simulado que lanza una excepción): la excepción llega al llamante y no se devuelve vacío;
  - `UserDirectoryMockedIntegrationTest`: la aplicación sigue arrancando con `UserDirectory` simulado.
- Verificar: `./mvnw -Dtest='DatabaseUserDirectory*Test,UserDirectoryMockedIntegrationTest' test`
- [x] Hecho: 11 tests en verde (5 nuevos de integración, 2 unitarios del criterio 6 y los que ya había), y `ModularityTests` sigue en verde

### 3. Fijar los departamentos de un técnico (criterios 7 a 12)

- Ficheros:
  - `identity/admin/TechnicianDepartmentService.java` (nuevo subpaquete interno, como `catalog`): `requireAnyRole(ADMIN)`; comprueba que el usuario existe (404 `USER_NOT_FOUND`) y es `TECHNICIAN` (422 `USER_NOT_TECHNICIAN`); quita los ids repetidos; valida que todos los departamentos existen y están activos (422 `INVALID_DEPARTMENT`, la excepción que ya existe); sustituye las pertenencias en una transacción; y, si el conjunto cambia, publica `AuditableAction.of(actor, "USER_DEPARTMENTS_CHANGED", "USER", userId, "antes → después")` en la misma transacción.
  - `identity/admin/UserNotFoundException.java` y `UserNotTechnicianException.java` (extienden `DomainException`).
  - `identity/web/UserController.java`: `PUT /api/v1/users/{id}/departments`.
  - `identity/web/UserDepartmentsRequest.java`, `UserDepartmentsResponse.java` y `DepartmentSummary.java` (records).
- Test que lo demuestra:
  - `TechnicianDepartmentServiceTest` (unitario): sustituir, lista vacía, ids repetidos, departamento inactivo o inexistente, usuario que no es técnico o no existe, y auditoría solo si cambia algo (criterios 7 a 11);
  - `UserControllerTest` (web): 200 con la respuesta, 401, 403 `FORBIDDEN`, 404, 422 de cada caso y 422 `VALIDATION_ERROR` por `null`, ids no positivos o más de 20 (criterios 7 y 9 a 12);
  - `TechnicianDepartmentsIntegrationTest` (Testcontainers, con la petición HTTP y el token de un `ADMIN`): después del `PUT`, `departmentIdsOf` devuelve los nuevos y hay una fila en `audit_logs` (criterios 7 y 8).
- Verificar: `./mvnw -Dtest='TechnicianDepartment*Test,UserControllerTest' test`
- [x] Hecho: `TechnicianDepartmentServiceTest` (7), `UserControllerTest` (11, con los del perfil y el listado) y `TechnicianDepartmentsIntegrationTest` (4, de punta a punta) en verde. Se compara y se sustituye solo sobre los departamentos activos: las pertenencias a departamentos dados de baja se conservan y vuelven a contar si se reactivan (Q-3). Lo prueban `TechnicianDepartmentsIntegrationTest.setDepartments_keepsTheMembershipsOfDeactivatedDepartments` (`@Tag("regression")`, detectado por `spec-verifier`) y `TechnicianDepartmentServiceTest`, que pasa a 8 tests.

### 4. Listar técnicos (criterio 13)

- Ficheros:
  - `identity/admin/TechnicianQueryService.java`: `requireAnyRole(ADMIN)`; técnicos ordenados por fecha de alta e id, de más reciente a más antiguo, con `shared.PageCursor` y `shared.CursorPage`, como la auditoría. Los departamentos de toda la página se leen en una sola consulta, sin una por técnico.
  - `UserRepository`: la consulta paginada por rol y cursor.
  - `identity/web/UserController.java`: `GET /api/v1/users` con `role`, `pageSize` (1 a 100, por defecto 20) y `pageToken`. Si `role` no es `TECHNICIAN`, o falta, 422 `VALIDATION_ERROR`.
  - `identity/web/TechnicianResponse.java`.
- Test que lo demuestra:
  - `TechnicianQueryServiceTest` (unitario): una sola consulta de departamentos por página, y página vacía sin consultarlos;
  - `UserControllerTest`: 200 con `items` y `nextPageToken`, 422 sin `role` o con otro rol, 400 `INVALID_PAGE_TOKEN`, 401 y 403;
  - `TechnicianQueryIntegrationTest` (Testcontainers): solo técnicos, orden y paso de página con `pageToken`, y departamentos inactivos excluidos.
- Verificar: `./mvnw -Dtest='TechnicianQuery*Test,UserControllerTest' test`
- [x] Hecho: `TechnicianQueryServiceTest` (3) y los casos del listado en `UserControllerTest`. El de integración va en `TechnicianDepartmentsIntegrationTest` (paso de página con `pageToken` y 403 del operador), en lugar de una clase aparte. Los departamentos inactivos quedan fuera por la misma consulta que ya prueba el paso 1

### 5. Departamentos en el perfil (criterio 14)

- Ficheros: `identity/web/UserResponse.java` (gana `departments`) y `UserController.me()`, que los lee con `UserDirectory.departmentIdsOf` y los nombres del repositorio de departamentos, ordenados por nombre. Para quien no es técnico, lista vacía sin consultar.
- Test que lo demuestra: `UserControllerTest` (técnico con departamentos ordenados por nombre, técnico sin departamentos y otros roles con lista vacía) y `AuthIntegrationTest` (el perfil real de un técnico con departamentos).
- Verificar: `./mvnw -Dtest='UserControllerTest,AuthIntegrationTest' test`
- [x] Hecho: el perfil lee los nombres con la misma consulta del listado (`TechnicianQueryService.departmentsOf`), ya ordenada por nombre, en lugar de `departmentIdsOf` más los nombres. Probado en `UserControllerTest` y, con el perfil real de un técnico, en `TechnicianDepartmentsIntegrationTest` (no hacía falta tocar `AuthIntegrationTest`). El registro, que siempre crea un ciudadano, devuelve `departments` vacío

### 6. Técnicos de ejemplo con departamentos (criterio 15)

- Ficheros: `src/main/resources/db/seed/afterMigrate.sql`. Cada uno de los 9 técnicos recibe uno o dos departamentos por nombre (no por id), con `on conflict do nothing`. Cada departamento queda con al menos un técnico y `tecnico@` tiene dos.
- Test que lo demuestra: `DevSeedIntegrationTest`: todos los técnicos tienen al menos un departamento, los seis departamentos tienen al menos un técnico, hay uno con dos, y aplicar el seed dos veces no duplica nada.
- Verificar: `./mvnw -Dtest=DevSeedIntegrationTest test`
- [x] Hecho: 18 tests en verde (2 nuevos). Tres técnicos tienen dos departamentos (`tecnico@`, `tecnico8@` y `tecnico9@`); el test de "dos veces" vuelve a aplicar el seed con `ResourceDatabasePopulator`

### 7. Contrato, documentación y cierre (criterio 16)

- Ficheros:
  - `docs/api/openapi.json`, regenerado. Solo gana las dos rutas nuevas y `departments` en el perfil.
  - `docs/development.md`: los departamentos de los técnicos de ejemplo.
  - AGENTS.md, "Estado de implantación" → "Directorio de usuarios": los dos métodos nuevos, para quien implemente la #225 y la #192.
  - `docs/specs/lifecycle/deuda-tecnica.md`, D-L5: "Revisar cuando" pasa a indicar que `identity` ya da los departamentos y que se resuelve con la #225. No se cierra aquí, porque la cierra José al aplicarla.
  - `CHANGELOG.md`.
- Test que lo demuestra: `OpenApiContractTest` y `ModularityTests`.
- Verificar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y después `./mvnw -B verify`.
- [x] Hecho: el contrato solo añade (dos rutas nuevas, `departments` en el perfil y sus esquemas). El método del listado se llama `findTechnicians` para no quitarle a la auditoría el `operationId` `find`

### 8. Departamentos actuales de un técnico (criterio 17; revisión de la PR #280)

- Ficheros: `TechnicianQueryService.technicianDepartments(userId)` (`requireAnyRole(ADMIN)`, 404 y 422 como en el `PUT`); `UserController`: `GET /api/v1/users/{id}/departments`; `docs/api/openapi.json` regenerado (solo añade); D-I4 en `docs/specs/identity/deuda-tecnica.md`.
- Test que lo demuestra: `TechnicianQueryServiceTest` (+3), `UserControllerTest` (+2) y `TechnicianDepartmentsIntegrationTest` (+1).
- Verificar: `./mvnw -Dtest='TechnicianQueryServiceTest,UserControllerTest,TechnicianDepartmentsIntegrationTest,OpenApiContractTest' test`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1631, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (con el paso 8)
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 4 → `DatabaseUserDirectoryIntegrationTest`, `UserDepartmentRepositoryIntegrationTest`
  - Criterio 5 → `DatabaseUserDirectoryIntegrationTest` (sin contexto web)
  - Criterio 6 → `DatabaseUserDirectoryTest`
  - Criterios 7 a 12 → `TechnicianDepartmentServiceTest`, `UserControllerTest`, `TechnicianDepartmentsIntegrationTest`
  - Criterio 13 → `TechnicianQueryServiceTest`, `UserControllerTest`, `TechnicianDepartmentsIntegrationTest`
  - Criterio 14 → `UserControllerTest`, `TechnicianDepartmentsIntegrationTest`
  - Criterio 15 → `DevSeedIntegrationTest`
  - Criterio 16 → `ModularityTests`, `OpenApiContractTest`, `./mvnw -B verify`
- [x] `docs/api/openapi.json` regenerado
- [x] `workspace.dsl` y ADR: no cambia la estructura (todo dentro de `identity`)

## ¿Qué haría fallar esto?

- La migración choca con otra de la misma fecha en otra rama → Flyway falla al arrancar. Se ve en los tests de integración, y se cambia la fecha.
- Cambia el JSON de `/users/me` y algún test del frontend lo simula sin `departments` → lo detecta el paso 1 del plan de `frontend/016`, que regenera los tipos.
- `DevSeedIntegrationTest` depende de los nombres de los seis departamentos sembrados → si alguien los renombra en otra migración, el seed no los encuentra. Se ve en ese test.
- El listado de técnicos recibe un cursor de otro listado → `PageCursor` lo acepta, porque tiene el mismo formato, y solo da una página rara. Es igual en el resto de listados que usan `PageCursor`, así que no se trata aquí.

## Riesgos y notas

- Docker hace falta para los tests de integración. Si no hay Docker en local, el CI es la evidencia.
- El orden de las pertenencias en el detalle de la auditoría es por id, para que "antes → después" sea estable.
