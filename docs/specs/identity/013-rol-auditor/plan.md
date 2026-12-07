# Plan · identity/013 · Rol AUDITOR

Spec: [spec.md](spec.md) · Frontend: [plan de `frontend/019`](../../frontend/019-acceso-del-auditor/plan.md), en la misma PR · Issue: #207

Todo es de P1 (`identity`). Ningún paso cambia código de producción de otro módulo; el paso 3 solo **prueba** que sus acciones ya dan 403 al auditor.

**Base de la rama.** La spec amplía el alta de personal de la #306 (`identity/012`, `frontend/017`), que aún no está en `develop`. La rama `feature/auditor-role` trae `feature/staff-accounts` al empezar (paso 0) y la PR se abre cuando la #306 esté fusionada; si se abre antes, como borrador y diciendo que depende de ella.

## Pasos

### 0. Traer la #306 (5 min)

- Ficheros: ninguno propio. `git merge origin/feature/staff-accounts` en `feature/auditor-role`.
- Test que lo demuestra: la suite de `identity` en verde sobre la base nueva.
- Verificar: `./mvnw -Dtest='com.urbanpulse.backend.identity.**' test`
- [x] Hecho

### 1. El rol en el enum y en la base de datos (criterio 2) (20 min)

- Ficheros:
  - `identity/Role.java`: `AUDITOR`.
  - `src/main/resources/db/migration/V<yyyyMMddHHmm>__identity_allow_auditor_role.sql` (nueva): `alter table users drop constraint users_role_check` y la vuelve a crear con los cinco valores.
- Test que lo demuestra: `DatabaseMigrationTest` ya comprueba que el `CHECK` contiene exactamente `Role.values()`: en rojo al añadir `AUDITOR` al enum y en verde con la migración. Además, un caso que guarda un usuario `AUDITOR` y otro que comprueba que un valor fuera del enum sigue rechazado.
- Verificar: `./mvnw -Dtest='DatabaseMigrationTest,ModularityTests' test`
- [x] Hecho

### 2. La auditoría para el auditor (criterios 3, 4 y 5) (20–30 min)

- Ficheros:
  - `identity/audit/AuditLogQueryService.java`: `requireAnyRole(Role.ADMIN, Role.AUDITOR)` y su comentario.
  - `identity/web/AuditLogController.java`: el comentario y la descripción del 403 en OpenAPI ("Rol no permitido: solo `AUDITOR` y `ADMIN`").
  - `docs/api/openapi.json`, regenerado.
- Test que lo demuestra:
  - `AuditLogQueryIntegrationTest`: `AUDITOR` recibe 200 con las mismas entradas, filtros y páginas que el `ADMIN`; `CITIZEN`, `OPERATOR` y `TECHNICIAN`, 403; sin token, 401.
  - (`AuditLogQueryServiceTest` y `AuditLogControllerTest` no cambian: el primero solo prueba los nombres de los actores y el segundo simula el servicio, así que los roles los prueba el de integración.)
  - Criterio 5: revisión del contrato, `/api/v1/audit-logs` solo tiene `GET`.
- Verificar: `./mvnw -Dtest='AuditLog*Test,OpenApiContractTest' test` (regenerar con `-DupdateSnapshot=true` solo para `OpenApiContractTest`).
- Nota de la build: `/api/v1/audit-logs` no documenta sus respuestas de error en el contrato, así que `openapi.json` no cambia en este paso. El criterio 5 se cumple: la ruta solo tiene `GET`.
- [x] Hecho

### 3. Sin herencia de permisos (criterios 1, 6 y 7) (45–60 min)

- Ficheros: `src/test/java/com/urbanpulse/backend/identity/AuditorRoleIntegrationTest.java` (nuevo, aplicación entera con Testcontainers y un auditor real guardado en la base de datos). Ningún cambio de producción.
- Test que lo demuestra:
  - Criterio 1: el auditor entra con `POST /api/v1/auth/login`; el token lleva `roles: ["AUDITOR"]` y `GET /api/v1/users/me` devuelve `role: "AUDITOR"`.
  - Criterio 6: con su token, 403 `FORBIDDEN` en crear categoría y departamento, `PUT /api/v1/users/{id}/departments`, `POST /api/v1/users` y `GET /api/v1/users`, y sin cambios en la base de datos.
  - Criterio 7: con su token, 403 en `:validate` y `:assign` (`lifecycle`), `:set-priority` (`lifecycle`), la bandeja del personal y el mapa (`search`) y el activo urbano del operador (`urbancontext`).
- Verificar: `./mvnw -Dtest=AuditorRoleIntegrationTest test`
- Si alguna de las acciones del criterio 7 **no** da 403, se para: es un cambio en otro módulo y se habla con su dueño antes de seguir.
- Nota de la build: los 10 casos pasan sin tocar código de producción; con el mismo token, el auditor sí lee la auditoría (200), así que los 403 no vienen de un token no válido. En administración se comprueba además que no cambia el número de usuarios, categorías ni departamentos.
- [x] Hecho

### 4. Cuentas de auditor (criterios 8, 9 y 10) (30–45 min)

- Ficheros (de la #306, ya en la rama):
  - `identity/web/CreateStaffUserRequest.java`: `@Pattern(regexp = "OPERATOR|TECHNICIAN|AUDITOR")` y su `@Schema`.
  - `identity/web/UserListQuery.java`: `AUDITOR` en `@Pattern` y `allowableValues`.
  - `identity/admin/StaffAccountService.java` y `StaffQueryService.java`: `AUDITOR` en los roles que se crean y se listan; un auditor con departamentos da `USER_NOT_TECHNICIAN`, como el operador.
  - `docs/api/openapi.json`, regenerado.
- Test que lo demuestra:
  - `StaffAccountsIntegrationTest`: alta de un auditor (201, `Location`, `USER_CREATED` con el rol y entra como `AUDITOR`), con departamentos (422 sin crear nada), y el listado con y sin `role=AUDITOR`.
  - `StaffAccountServiceTest`, `StaffQueryServiceTest` y `UserControllerTest`: los valores admitidos.
- Verificar: `./mvnw -Dtest='Staff*Test,UserControllerTest,OpenApiContractTest' test`
- Nota de la build: los tres criterios los cubre `StaffAccountsIntegrationTest` de punta a punta; los tests unitarios de los servicios no cambian, porque solo cambian dos conjuntos de roles. En `openapi.json` solo cambian los valores admitidos de `role` (el `enum` y el `pattern`).
- [x] Hecho

### 5. Auditor de ejemplo, deuda y documentación (criterio 11) (20 min)

- Ficheros:
  - `src/main/resources/db/seed/afterMigrate.sql`: `auditor@urbanpulse.dev`, rol `AUDITOR`, contraseña `urbanpulse-dev`, `on conflict (email) do nothing`.
  - `docs/development.md`: fila del auditor en la tabla de usuarios de ejemplo.
  - `docs/specs/identity/deuda-tecnica.md`: D-I6 (escritura en `incidents` que solo exige sesión; se resuelve con una spec de Fernando que exija el rol).
  - `AGENTS.md`: cinco roles y el `AUDITOR` en "Estado de implantación" (solo lee la auditoría, sin herencia).
  - `CHANGELOG.md`.
- Test que lo demuestra: `DevSeedIntegrationTest`, una fila más (`auditor@urbanpulse.dev`, `AUDITOR`) y que lee la auditoría.
- Verificar: `./mvnw -Dtest=DevSeedIntegrationTest test`
- Nota de la build: además, en el C4 el auditor y su relación con la aplicación web dejan de ser `Futuro` (siguen como `Futuro` el servicio y el panel de auditoría), validado con la CLI de Structurizr.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde (pega aquí el resumen de la salida)
  - `Tests run: 1840, Failures: 0, Errors: 0, Skipped: 0` · `BUILD SUCCESS` (al final, con los arreglos de las revisiones)
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `AuditorRoleIntegrationTest`
  - Criterio 2 → `DatabaseMigrationTest`
  - Criterios 3 y 4 → `AuditLogQueryIntegrationTest` (`AuditLogControllerTest` simula el servicio y no cambia)
  - Criterio 5 → revisión de `docs/api/openapi.json`
  - Criterios 6 y 7 → `AuditorRoleIntegrationTest`
  - Criterios 8, 9 y 10 → `StaffAccountsIntegrationTest`
  - Criterio 11 → `DevSeedIntegrationTest`
- [x] `docs/api/openapi.json` regenerado
- [x] `workspace.dsl` y ADR: el auditor ya está en el C4 (`auditor`, tag `Futuro`). Se le quita el tag a la persona y a su relación con la aplicación web, porque ya existe; el panel y el servicio siguen como `Futuro`. Validado con la CLI de Structurizr.

## ¿Qué haría fallar esto?

- Que un módulo trate como personal "todo lo que no es `CITIZEN`" → lo detecta el paso 3 antes de abrir la PR.
- Que la migración choque con otra que también toque `users` en una PR paralela → la fecha del nombre la ordena (`out-of-order: true`) y `DatabaseMigrationTest` la comprueba.
- Que la #306 cambie antes de fusionarse → se vuelve a traer `feature/staff-accounts` y se repite el paso 4.

## Riesgos y notas

- La PR no se fusiona antes que la #306.
- El ADR-0021 sigue en `proposed` (José): esta PR lo implanta, pero no cambia su estado. **No se fusiona hasta que el ADR-0021 esté en `accepted`**; entonces se añade a "Vigentes" en `AGENTS.md` (lo señaló el `spec-verifier`).
- Tras el `spec-verifier`: el criterio 6 prueba también renombrar categorías y departamentos y leer una cuenta del personal y sus departamentos; el test del `CHECK` usa `@ejemplo.es` y borra su fila; los textos que aún decían "operadores y técnicos" o cuatro roles (`StaffAccountService`, `.agents/context/domain.md`, `docs/architecture.md`) incluyen al auditor.
