# Plan · 012 · Cuentas de personal

Spec: [spec.md](spec.md) · Pantallas: [frontend/017](../../frontend/017-cuentas-de-personal/plan.md), en la misma PR, después de este plan.

Todo queda dentro de `identity`. Los cambios en código existente de la spec `identity/011` (el listado) y de `identity/003` (el alta en `AuthService`) son del mismo dueño, P1, y se declaran en cada paso.

## Pasos

### 1. Listado de todo el personal (criterios 10, 11 y 13)

- Ficheros:
  - `identity/admin/TechnicianQueryService.java` → `StaffQueryService.java`, y su `TechnicianView` → `StaffView`: el listado pasa a ser de personal. `findTechnicians(pageSize, pageToken)` → `findStaff(Role role, int pageSize, String pageToken)`: con `role` nulo filtra `OPERATOR`, `TECHNICIAN` y `ADMIN`; con un rol, solo ese. Los departamentos de la página se siguen leyendo en una sola consulta, y quien no es técnico sale con la lista vacía. `departmentsOf(User)` y `technicianDepartments(Long)` no cambian, solo de clase.
  - `identity/web/TechnicianResponse.java` → `StaffUserResponse.java`, con `role`.
  - `identity/web/UserListQuery.java`: `role` opcional, con `@Pattern("OPERATOR|TECHNICIAN|ADMIN")`.
  - `identity/web/UserController.java`: `findTechnicians` → `findStaff`.
- Test que lo demuestra:
  - `StaffQueryServiceTest` (el de antes, renombrado): sin rol filtra los tres roles de personal, con rol filtra ese, una consulta de departamentos por página y vacíos para quien no es técnico;
  - `UserControllerTest`: sin `role` y con cada rol de personal da 200 con `role` en cada cuenta; `role=CITIZEN` u otro valor, 422 `VALIDATION_ERROR`; 401 y 403;
  - `StaffAccountsIntegrationTest` (nuevo, Testcontainers): un ciudadano no sale nunca, sin `role` salen operadores, técnicos y administradores, y con `role=OPERATOR` solo operadores. El paso de página ya lo prueba `TechnicianDepartmentsIntegrationTest`, que sigue en verde con `role=TECHNICIAN`.
- Verificar: `./mvnw -Dtest='StaffQueryServiceTest,UserControllerTest,StaffAccountsIntegrationTest,TechnicianDepartmentsIntegrationTest' test`
- [x] Hecho

### 2. Consulta de una cuenta (criterios 12 y 13)

- Ficheros: `StaffQueryService.findStaffUser(Long userId)`: `requireAnyRole(ADMIN)`; 404 `USER_NOT_FOUND` si no existe o es ciudadano; la cuenta con sus departamentos. `UserController`: `GET /api/v1/users/{id}`.
- Test que lo demuestra: `StaffQueryServiceTest` (personal, ciudadano, inexistente y sin rol `ADMIN` antes de leer nada) y `UserControllerTest` (200, 404, 401 y 403).
- Verificar: `./mvnw -Dtest='StaffQueryServiceTest,UserControllerTest' test`
- [x] Hecho

### 3. Alta de una cuenta de personal (criterios 1 a 9)

- Ficheros:
  - `identity/auth/AuthService.java`: el alta del registro (hash de la contraseña y 409 por el correo repetido) pasa a un método `createAccount(email, password, fullName, Role)`, que usan el registro, siempre con `CITIZEN`, y el alta de personal. Así no se duplica la traducción de la restricción `users_email_key` a `EMAIL_ALREADY_REGISTERED`. El registro no cambia de comportamiento.
  - `identity/admin/ActiveDepartments.java` (nuevo, interno): la comprobación de `TechnicianDepartmentService` (ids sin repetir, todos existen y están activos, si no 422 `INVALID_DEPARTMENT`) pasa aquí para usarla también en el alta, sin copiarla. `TechnicianDepartmentService` no cambia de comportamiento.
  - `identity/admin/StaffAccountService.java` (nuevo): `createStaffUser(fullName, email, password, Role, departmentIds)`. Pasos: `requireAnyRole(ADMIN)`; 422 `USER_NOT_TECHNICIAN` si llegan departamentos para un operador; departamentos activos; crear la cuenta con `AuthService.createAccount`; guardar las pertenencias; y publicar `AuditableAction` `USER_CREATED`, recurso `USER`, con el detalle `"Rol: TECHNICIAN; departamentos: 1, 2"` (o `ninguno`). Todo en una transacción: si algo falla, no queda nada.
  - `identity/web/CreateStaffUserRequest.java` (nuevo, `record` con Bean Validation y el correo normalizado, como `RegisterRequest`).
  - `UserController`: `POST /api/v1/users`, 201 con `Location` a `/api/v1/users/{id}`.
- Test que lo demuestra:
  - `StaffAccountServiceTest` (unitario): operador, técnico con y sin departamentos, ids repetidos, departamento inactivo o inexistente, operador con departamentos, sin rol `ADMIN` antes de escribir nada, y el detalle de la auditoría sin correo ni contraseña (criterios 1, 2, 4, 7, 8 y 9);
  - `AuthIntegrationTest` y `AuthControllerTest`, que ya cubren el registro, siguen en verde sin tocarlos: el registro crea ciudadanos y da 409 con un correo repetido;
  - `UserControllerTest`: 201 con `Location` y sin contraseña en el cuerpo; 422 `VALIDATION_ERROR` por cada campo del criterio 6 (también rol `ADMIN` y `CITIZEN`); 409; 422 de los dos códigos de dominio; 401 y 403 (criterios 1, 5, 6, 7, 8 y 9);
  - `StaffAccountsIntegrationTest` (Testcontainers, con la petición HTTP y el token de un `ADMIN`):
    - el alta de un técnico con dos departamentos;
    - la persona entra con su contraseña y `/users/me` da su rol y sus departamentos;
    - `departmentIdsOf` los devuelve y hay una fila `USER_CREATED` en `audit_logs` (criterios 2, 3 y 4);
    - el correo repetido con otras mayúsculas da 409 (criterio 5);
    - un departamento inactivo no crea la cuenta (criterio 7).
- Verificar: `./mvnw -Dtest='StaffAccountServiceTest,TechnicianDepartmentServiceTest,UserControllerTest,AuthControllerTest,AuthIntegrationTest,StaffAccountsIntegrationTest' test`
- [x] Hecho

### 4. Contrato, documentación y suite completa (criterio 14)

- Ficheros:
  - `docs/api/openapi.json`, regenerado. Añade `POST /users` y `GET /users/{id}`, `role` en el listado y `StaffUserResponse` en lugar de `TechnicianResponse`. Cambia también el `operationId` del listado.
  - `docs/specs/identity/deuda-tecnica.md`: D-I5.
  - `AGENTS.md` ("Autenticación" y "Directorio de usuarios"): el registro sigue creando ciudadanos y el personal lo da de alta el `ADMIN` con `POST /api/v1/users`.
  - `docs/development.md`: cómo crear personal en local además de los usuarios de ejemplo.
  - Nota en el criterio 13 de `identity/011`: el listado admite ahora todo el personal (spec `identity/012`, criterio 11).
  - `CHANGELOG.md`: entrada en `[Unreleased]` → `Added`.
- Test que lo demuestra: `OpenApiContractTest`, `ModularityTests` y la suite completa.
- Verificar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`, y después `./mvnw -B verify`.
- [x] Hecho: `Tests run: 1659, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. El contrato quita `TechnicianResponse` y `CursorPageTechnicianResponse`, añade `CreateStaffUserRequest`, `StaffUserResponse` y `CursorPageStaffUserResponse`, cambia el listado (`findStaff`, `role` opcional) y añade `POST /users` y `GET /users/{id}`.

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1659, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1, 2, 4, 7, 8 y 9 → `StaffAccountServiceTest`, `UserControllerTest`
  - Criterios 2, 3, 4, 5 y 7 → `StaffAccountsIntegrationTest`
  - Criterio 6 → `UserControllerTest`
  - Criterios 10, 11 y 13 → `StaffQueryServiceTest`, `UserControllerTest`, `StaffAccountsIntegrationTest`
  - Criterio 12 → `StaffQueryServiceTest`, `UserControllerTest`
  - Criterio 14 → `OpenApiContractTest`, `ModularityTests`, verify
- [x] La contraseña no aparece en ninguna respuesta, log ni detalle de auditoría (lo comprueban los tests del criterio 1 y del 4)

## ¿Qué haría fallar esto?

- Renombrar el esquema `TechnicianResponse` rompe la compilación del frontend → se arregla en el paso 1 del plan de `frontend/017`, en la misma PR, antes de subir.
- Otra PR abierta que regenere `docs/api/openapi.json` (#291, #292) entra antes → se trae `develop` y se vuelve a generar la instantánea.
- Al sacar `createAccount` del registro cambia algo del alta pública → lo protegen los tests del registro que ya existen, que deben seguir en verde sin tocarlos.
