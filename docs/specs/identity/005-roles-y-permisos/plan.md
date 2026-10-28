# Plan · identity/005 · Roles y permisos por acción

Spec: [spec.md](spec.md) · Issue: #42 (`Closes #42`) · Rama: `feature/identity-roles`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

La rama sale de la del PR #66 (`feature/identity-facade-signatures`), que a su vez sale de la del PR #65. Se puede construir ya. El PR se abre contra `develop` y se fusiona después de los PR #65 y #66.

Ficheros de `identity` (P1), en `src/main/java/com/urbanpulse/backend/identity/`:

- **Nuevo, API pública:** `ForbiddenException.java`.
- **Cambia, API pública:** `CurrentUserService.java`, que gana `requireAnyRole`.
- **Cambia, interno:** `auth/JwtCurrentUserService.java`, con su implementación.

### 0. Línea base

- Comprobar que la rama tiene los commits de los PR #65 y #66, y ejecutar la suite.
- Si alguno de los dos PR ha cambiado por la review antes de construir, traer esos cambios a esta rama.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 1. `ForbiddenException` y `requireAnyRole`

- Ficheros:
  - `identity/ForbiddenException.java`: extiende `DomainException` con 403, `FORBIDDEN` y el mensaje "No tienes permiso para hacer esta acción", que no nombra ningún rol.
  - `identity/CurrentUserService.java`: añade `void requireAnyRole(Role... roles)`, con el Javadoc del contrato de la spec. Es un método abstracto, no `default`: así, un `@MockitoBean` no hace nada al llamarlo (criterio 6).
  - `identity/auth/JwtCurrentUserService.java`:
    - si no recibe ningún rol, lanza `IllegalArgumentException`;
    - si no, usa `currentUserRoles()`, que da el 401 cuando no hay token;
    - si el usuario no tiene ninguno de los roles pedidos, lanza `ForbiddenException`.
- Test que lo demuestra, en `identity/auth/JwtCurrentUserServiceTest` (unitario, con la petición simulada en `RequestContextHolder`):
  - criterio 1: un `OPERATOR` pasa con `requireAnyRole(OPERATOR)` y con `requireAnyRole(TECHNICIAN, OPERATOR)`;
  - criterio 2: un `CITIZEN` con `requireAnyRole(OPERATOR)` recibe `ForbiddenException`, y su mensaje no contiene `OPERATOR`;
  - criterio 3: sin token, `UnauthenticatedException`; con un token mal formado, `InvalidTokenException`;
  - criterio 4: un `ADMIN` con `requireAnyRole(OPERATOR)` recibe `ForbiddenException`;
  - criterio 5: `requireAnyRole()` sin argumentos lanza `IllegalArgumentException`.
- Verificar: `./mvnw -Dtest=JwtCurrentUserServiceTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. El 401 y el 403 de punta a punta, y los tests de otros módulos

- Ficheros (solo tests): `identity/RequireRoleIntegrationTest.java`.
  - Usa un controlador solo de test, anidado en el test y registrado con `@Import`, como `ErrorTestController` de la spec `identity/002`.
  - `GET /test/roles/operator-only` llama a `requireAnyRole(Role.OPERATOR)` y devuelve 200.
  - Los tokens se emiten con `JwtTokenService` para un usuario con el rol de cada caso.
- Test que lo demuestra:
  - `RequireRoleIntegrationTest` (`@SpringBootTest`, la aplicación entera):
    - criterio 1: con un token de `OPERATOR`, 200;
    - criterio 2: con un token de `CITIZEN`, 403 en ProblemDetail, con `code = FORBIDDEN`, `requestId` y un `detail` que no nombra el rol;
    - criterio 3: sin token, 401 `UNAUTHENTICATED`; con un token mal formado, 401 `INVALID_TOKEN`;
    - criterio 4: con un token de `ADMIN`, 403.
  - `identity/RequireRoleMockedTest.java` (`@WebMvcTest` del mismo controlador de test, con `@MockitoBean CurrentUserService`), para el criterio 6:
    - sin configurar el mock, 200;
    - con `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR)`, 403 `FORBIDDEN`.
  - Criterio 7: `ModularityTests`.
- Verificar: `./mvnw -Dtest='RequireRoleIntegrationTest,RequireRoleMockedTest,ModularityTests' test` y después `./mvnw -B verify`.
- [x] Hecho

### 3. Guía y documentación

- Ficheros:
  - `.agents/skills/backend-module/SKILL.md`, regla 8 ("Permisos"):
    - el rol se exige en el servicio, al empezar la acción, con `currentUserService.requireAnyRole(...)`;
    - primero el rol y después la propiedad del recurso;
    - `ADMIN` no hereda nada;
    - no se crean 403 propios.
  - `.agents/skills/backend-module/references/examples.md`: el ejemplo de servicio con `requireAnyRole`.
  - `.agents/skills/testing/reference.md`:
    - se cierra el `[PENDIENTE]` del 403: con el mock, `doThrow(new ForbiddenException())`, y en un test de punta a punta, un token del rol que no vale;
    - cada acción protegida tiene sus tests de 401, 403 y éxito.
  - Después, `bash .agents/scripts/sync-claude.sh`.
  - `AGENTS.md`, "Estado de implantación": `requireAnyRole` y `ForbiddenException` existen, y cada bloque los usa en sus servicios.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` (sin cambios pendientes después de añadirlos) y `./mvnw -B verify`.
- [x] Hecho

### 4. Revisión y PR

- Lanzar el subagente `spec-verifier` con `docs/specs/identity/005-roles-y-permisos/spec.md`, y después `/code-review` sobre el diff de esta rama respecto a la del PR #66.
- Preparar el texto del PR con la plantilla del repositorio, `Closes #42` y estas notas:
  - para José: puede cambiar `TransitionForbiddenException` por `requireAnyRole` y cerrar su deuda D-L3;
  - para Fernando: con esto puede resolver sus deudas D-10 y D-11 en su bloque;
  - para todos: el mock no rompe nada.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 484, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-27)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterio 1 → `JwtCurrentUserServiceTest` y `RequireRoleIntegrationTest` (200)
  - Criterio 2 → `JwtCurrentUserServiceTest` y `RequireRoleIntegrationTest` (403 ProblemDetail)
  - Criterio 3 → `JwtCurrentUserServiceTest` y `RequireRoleIntegrationTest` (401)
  - Criterio 4 → `JwtCurrentUserServiceTest` y `RequireRoleIntegrationTest` (`ADMIN`)
  - Criterio 5 → `JwtCurrentUserServiceTest` (sin roles) y `RequireRoleIntegrationTest` (500 `INTERNAL_ERROR`)
  - Criterio 6 → `RequireRoleMockedTest`
  - Criterio 7 → `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: todavía no existe (issue #39). No aplica.
- [x] `workspace.dsl` y ADR: no cambian. Se aplica ADR-0001 tal como está, sin Spring Security.

## ¿Qué haría fallar esto?

- **`requireAnyRole` como método `default` de la interfaz:** un `@MockitoBean` lo simularía igual, pero un `@Mock` con `CALLS_REAL_METHODS` lo ejecutaría. Se evita haciéndolo abstracto, y el criterio 6 lo comprueba.
- **Un bloque que se olvide de llamar a `requireAnyRole`:** el mecanismo no lo detecta solo, porque no hay interceptor. Lo cubren la guía y la regla de `AGENTS.md` de probar el 401 y el 403 de cada acción protegida.
- **Que el `detail` del 403 nombre los roles:** lo comprueban el test unitario y el de punta a punta.

## Riesgos y notas

- Una petición con datos no válidos puede recibir un 422 antes que el 401 o el 403. Es lo que acepta la spec para la v1.
- El PR #86 de José usa `TransitionForbiddenException` hasta que llegue esto. El cambio es una línea en su servicio, y lo hace él.
- Cambios tras `spec-verifier` y `/code-review`:
  - Guía: `requireAnyRole` solo en los métodos que llegan desde una petición HTTP, no en los que otro módulo llama desde un listener (darían siempre 401). En los tests, `verify(...).requireAnyRole(...)` para detectar que alguien se ha olvidado de llamarlo, y configurar `currentUserRoles()` si el servicio decide según él.
  - La guía de ADR-0001 de la skill `testing` sale de la nota `[si ADR-0007]`, y la regla de seguridad de `AGENTS.md` ya dice que el rol se exige en el servicio.
  - Tests nuevos: el 500 del criterio 5 de punta a punta, y `requireAnyRole` fuera de una petición.
- Hallazgos que se dejan como están: el token se lee y verifica 2 o 3 veces por petición (una verificación HMAC de microsegundos) y `RequireRoleIntegrationTest` arranca su propio contexto con PostgreSQL (unos segundos más de CI).
