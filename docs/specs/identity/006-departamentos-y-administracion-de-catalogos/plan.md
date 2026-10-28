# Plan · identity/006 · Departamentos y administración de los catálogos

Spec: [spec.md](spec.md) · Issue: #43 (`Closes #43`) · Rama: `feature/identity-departments`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

La rama sale de la del PR #67 (categorías) e incluye la del PR #89 (`requireAnyRole`). El PR se abre contra `develop` y se fusiona después de los dos.

Ficheros de `identity` (P1), en `src/main/java/com/urbanpulse/backend/identity/`:

- **`domain/`:**
  - nuevos: `Department.java` y `DepartmentRepository.java`;
  - cambian: `Category.java` (gana `departmentId` y `active`) y `CategoryRepository.java`.
- **`catalog/`:**
  - cambian: `DatabaseCatalogService.java` y `CategoryQueryService.java`;
  - nuevos: `DepartmentQueryService.java` y `CatalogAdminService.java`.
- **Paquete raíz:** el Javadoc de `CatalogService.java`, y las excepciones nuevas:
  - `CategoryNotFoundException` y `DepartmentNotFoundException` (404);
  - `CategoryNameTakenException`, `DepartmentNameTakenException` y `DepartmentInUseException` (409);
  - `InvalidDepartmentException` (422).

  Van en la raíz porque forman parte del contrato de la API y otros módulos pueden recibirlas.
- **`web/`:** `CategoryController.java` (cambia), `DepartmentController.java` (nuevo) y los DTO de la spec.

### 0. Línea base

- Comprobar que la rama tiene los últimos commits de los PR #67 y #89. Si han cambiado por la review, traerlos.
- Ejecutar la suite.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 1. Tabla `departments`, departamento de cada categoría y baja lógica

- Ficheros:
  - `src/main/resources/db/migration/V<yyyyMMddHHmm>__identity_create_departments.sql`:
    - crea `departments` (`id`, `name`, `active`) con el índice único `departments_name_key` sobre `lower(name)`, e inserta los 6 departamentos;
    - en `categories`, añade `active` (`default true`) y `department_id`. Primero admite nulos; después asigna el departamento de cada categoría inicial según el reparto de la spec, y por último lo pone `not null` y con clave ajena a `departments`;
    - cambia `categories_name_key` a un índice único sobre `lower(name)`, con el mismo nombre.
  - `identity/domain/Department.java` y `DepartmentRepository.java`.
  - `identity/domain/Category.java`: gana `departmentId` y `active`.
  - `identity/domain/CategoryRepository.java`: gana `findAllByActiveTrueOrderByNameAsc()`.
- Test que lo demuestra:
  - `identity/domain/DepartmentRepositoryIntegrationTest` (Testcontainers):
    - los 6 departamentos iniciales, por nombre y activos;
    - un nombre repetido con otras mayúsculas viola `departments_name_key`.
  - `identity/domain/CategoryRepositoryIntegrationTest`:
    - cada categoría inicial tiene el departamento del reparto (criterio 2 en la base de datos);
    - un nombre repetido con otras mayúsculas viola `categories_name_key` (criterio 9 en la base de datos);
    - una categoría sin departamento se rechaza.
  - La aplicación arranca con `validate`.
- Verificar: `./mvnw -Dtest='DepartmentRepositoryIntegrationTest,CategoryRepositoryIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. `CatalogService` real

- Ficheros:
  - `identity/catalog/DatabaseCatalogService.java`:
    - `categoryExists` solo da `true` para una categoría activa;
    - `departmentOf` da el departamento de cualquier categoría que exista, activa o no;
    - `departmentExists` solo da `true` para un departamento activo.
  - `identity/CatalogService.java`: el Javadoc con la semántica final de la spec, sin la mención a la deuda D-I1.
  - `docs/specs/identity/deuda-tecnica.md`: la deuda D-I1 pasa a "Cerrada (spec identity/006)".
- Test que lo demuestra, en `identity/catalog/DatabaseCatalogServiceIntegrationTest`:
  - criterios 3, 4 y 5, con categorías y departamentos activos e inactivos (desactivados con `JdbcTemplate` en el propio test), ids que no existen y `null`;
  - el test `departments_untilIssue43_doNotExist` del PR #67 comprobaba justo lo que esta spec cambia. Se sustituye por los del criterio 3 y 4: no es debilitar un test, sino cambiar el comportamiento que pide la spec.
- Verificar: `./mvnw -Dtest=DatabaseCatalogServiceIntegrationTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 3. Consultas: departamentos, una categoría y los inactivos

- Ficheros:
  - `identity/catalog/DepartmentQueryService.java` y `identity/catalog/CategoryQueryService.java`:
    - listado de activos;
    - listado con inactivos, que llama primero a `requireAnyRole(Role.ADMIN)`;
    - búsqueda por id, que da 404 con `DepartmentNotFoundException` o `CategoryNotFoundException`.
  - `identity/web/DepartmentController.java`: `GET /api/v1/departments` (con `includeInactive`) y `GET /api/v1/departments/{id}`.
  - `identity/web/CategoryController.java`: añade `includeInactive` y `GET /api/v1/categories/{id}`.
  - `identity/web/CategoryResponse.java` gana `departmentId` y `active`. Nuevo `identity/web/DepartmentResponse.java`.
- Test que lo demuestra:
  - `identity/web/DepartmentControllerTest` y `CategoryControllerTest` (`@WebMvcTest`): respuestas, 404 y el 403 de `includeInactive` con `doThrow`.
  - `identity/CatalogQueryIntegrationTest` (Testcontainers, con tokens emitidos con `JwtTokenService` como en el PR #89):
    - criterio 1: los 6 departamentos sin token;
    - criterio 2: el `departmentId` de cada categoría;
    - criterio 13: con `includeInactive=true` como `ADMIN` salen también los inactivos; como `OPERATOR` responde 403, y sin token, 401;
    - criterio 14: el 404 de las consultas por id.
- Verificar: `./mvnw -Dtest='DepartmentControllerTest,CategoryControllerTest,CatalogQueryIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 4. Administración de departamentos

- Ficheros:
  - `identity/catalog/CatalogAdminService.java` (empieza con departamentos). Cada método llama primero a `requireAnyRole(Role.ADMIN)`:
    - `createDepartment` y `updateDepartment`: limpian los espacios del nombre, y si choca con `departments_name_key` lanzan `DepartmentNameTakenException`. Solo esa restricción se traduce, igual que en el registro de usuarios;
    - `deactivateDepartment`: si tiene categorías activas, lanza `DepartmentInUseException`;
    - `activateDepartment`;
    - repetir una baja o una reactivación no da error.
  - Las excepciones del paquete raíz que usa este paso.
  - `identity/web/DepartmentController.java`: `POST`, `PATCH`, `:deactivate` y `:activate`, con `CreateDepartmentRequest` y `UpdateDepartmentRequest`.
- Test que lo demuestra:
  - `identity/catalog/CatalogAdminServiceTest` (unitario, con los repositorios y `CurrentUserService` simulados): que llama a `requireAnyRole(Role.ADMIN)` (con `verify`), el 409 del nombre y el 409 `DEPARTMENT_IN_USE`.
  - `identity/web/DepartmentControllerTest`: 201 con `Location`, 200, 404, 409, 422 de validación (criterio 16), y 401/403 con `doThrow`.
  - `identity/CatalogAdminIntegrationTest` (Testcontainers):
    - criterio 6: crear;
    - criterio 8: renombrar sin tocar lo que no se envía;
    - criterio 9: nombre repetido con otras mayúsculas;
    - criterio 12: no se puede dar de baja un departamento con categorías activas, y sí uno sin ellas;
    - criterio 15: 401 sin token, y 403 como `OPERATOR`.
- Verificar: `./mvnw -Dtest='CatalogAdminServiceTest,DepartmentControllerTest,CatalogAdminIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 5. Administración de categorías

- Ficheros:
  - `identity/catalog/CatalogAdminService.java`, con `createCategory`, `updateCategory`, `deactivateCategory` y `activateCategory`:
    - el departamento tiene que existir y estar activo; si no, `InvalidDepartmentException` (422), también al reactivar una categoría cuyo departamento está inactivo;
    - si el nombre está repetido, `CategoryNameTakenException`.
  - Las excepciones que faltan.
  - `identity/web/CategoryController.java`: `POST`, `PATCH`, `:deactivate` y `:activate`, con `CreateCategoryRequest` y `UpdateCategoryRequest`.
- Test que lo demuestra:
  - `CatalogAdminServiceTest`: `requireAnyRole(Role.ADMIN)`, el 422 del departamento y el 409 del nombre.
  - `CategoryControllerTest`: 201 con `Location`, 200, 404, 409, 422 (`INVALID_DEPARTMENT` y validación), 401 y 403.
  - `CatalogAdminIntegrationTest`:
    - criterio 7: crear;
    - criterio 8: cambiar el nombre o el departamento;
    - criterio 9: nombre repetido;
    - criterio 10: departamento inexistente o inactivo;
    - criterio 11: dar de baja quita la categoría del listado público, reactivarla la devuelve, y repetirlo no da error;
    - criterio 16: sin `departmentId`, 422.
- Verificar: `./mvnw -Dtest='CatalogAdminServiceTest,CategoryControllerTest,CatalogAdminIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 6. Documentación

- Ficheros:
  - `AGENTS.md`, la línea del catálogo: categorías y departamentos reales, `departmentOf` y `departmentExists` reales, y la administración solo para `ADMIN`.
  - `CHANGELOG.md`, en `[Unreleased]`:
    - `Added`: los departamentos, la administración y los endpoints;
    - `Changed`: `CategoryResponse` gana campos, y `categoryExists` solo cuenta las categorías activas.
  - La spec pasa a `estado: implementada`.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 7. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a la rama del PR #89.
- Preparar el texto del PR, con `Closes #43` y notas para cada persona:
  - José: ya puede usar `departmentOf` real y cerrar su deuda D-L2;
  - Fernando: `categoryExists` cuenta solo las categorías activas;
  - Javi: los departamentos para el filtro de RF07;
  - frontend: los campos nuevos.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 577, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-28)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterios 1 y 2 → `CatalogQueryIntegrationTest` y los tests de repositorio
  - Criterios 3, 4 y 5 → `DatabaseCatalogServiceIntegrationTest`
  - Criterios 6, 8, 9 y 12 (departamentos) → `CatalogAdminIntegrationTest`, `DepartmentControllerTest` y `CatalogAdminServiceTest`
  - Criterios 7, 8, 9, 10 y 11 (categorías) → `CatalogAdminIntegrationTest`, `CategoryControllerTest` y `CatalogAdminServiceTest`
  - Criterios 13 y 14 → `CatalogQueryIntegrationTest` y los tests de controlador
  - Criterio 15 → `CatalogAdminIntegrationTest` y los tests de controlador
  - Criterio 16 → los tests de controlador y `CatalogAdminIntegrationTest`
  - Criterio 17 → la deuda D-I1, `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: todavía no existe (issue #39). No aplica.
- [x] `workspace.dsl` y ADR: no cambian.

## ¿Qué haría fallar esto?

- **Un servicio de administración que se olvide de `requireAnyRole(Role.ADMIN)`:** con el mock pasaría sin avisar. Lo detectan el `verify` de `CatalogAdminServiceTest` y los 403 de los tests de integración, que usan la implementación real.
- **La migración sobre una base de datos que ya tenga categorías creadas a mano:** no hay, porque crearlas llega con esta spec. La migración asigna el departamento por nombre; si apareciera una categoría sin reparto, `not null` fallaría y lo veríamos al arrancar.
- **Dos administradores que crean el mismo nombre a la vez:** lo resuelve el índice único, que se traduce a 409.
- **Dar de baja un departamento mientras otra petición le asigna o reactiva una categoría:** podría quedar una categoría activa en un departamento inactivo. Se evita bloqueando la fila del departamento (`SELECT ... FOR UPDATE`) en la baja y al comprobar que el departamento está activo (hallazgo de `/code-review`).
- **Que algún test de otro módulo dependa de `departmentOf` vacío:** hoy ninguno lo usa fuera de `identity`. Lo comprueba la suite completa.

## Riesgos y notas

- La migración cambia `categories`, creada por la del PR #67. Si el #67 se fusiona y alguien arranca antes que esto, no pasa nada: esta migración es posterior y la modifica.
- Al traer `develop`, `AGENTS.md` y el `CHANGELOG.md` pueden chocar con los PR #67, #88, #89 y el del callback. Se resuelve conservando las líneas de las dos ramas.
- Cambios durante el build:
  - Los 4 DTO de petición quitan los espacios del nombre en su constructor, antes de validarlo, como `LoginRequest` con el correo. Si no, un nombre `"   "` (o hecho solo de espacios Unicode) pasaba la validación y se guardaba vacío, y uno de 100 caracteres con espacios alrededor daba 422 aunque cabía.
  - Tras `spec-verifier`: el 401 de `PATCH` y `:activate` de punta a punta, y el 422 antes que el 401/403 anotado como supuesto en la spec.
  - Tras `/code-review`: el bloqueo del departamento, el índice `categories_department_id_idx` en la migración (aún sin fusionar) y una sola función para traducir el 409 del nombre. Se deja como está que `DepartmentQueryService` y `CategoryQueryService` se parezcan: son dos servicios pequeños, uno por catálogo.
  - `CatalogAdminIntegrationTest` no es `@Transactional`: así los 409 de los índices únicos se comprueban de verdad contra PostgreSQL. Cada test crea sus datos con nombres que empiezan por "Prueba", y al terminar se borran y se reactiva la lista inicial, porque la base de datos se comparte con los demás tests de integración.
