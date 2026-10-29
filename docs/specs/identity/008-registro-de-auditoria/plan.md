# Plan · identity/008 · Registro de auditoría

Spec: [spec.md](spec.md) · Issue: #44 (`Closes #44`) · Rama: `feature/identity-audit-log`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

La rama sale de `develop` con el PR #101 (contrato OpenAPI) ya fusionado: el endpoint nuevo obliga a regenerar `docs/api/openapi.json` (paso 4).

Ficheros:

- **`shared/` (API pública, P1):** nuevo `AuditableAction.java`.
- **`identity/audit/` (interno):** `AuditLog.java`, `AuditLogRepository.java`, `AuditLogListener.java` y `AuditLogQueryService.java`.
- **`identity/web/`:** `AuditLogController.java`, `AuditLogEntryResponse.java` y `AuditLogQuery.java` (los parámetros de la consulta).
- **`identity/catalog/CatalogAdminService.java`:** publica `AuditableAction`. Las entidades `Category` y `Department` dicen si un cambio cambia algo.
- **Migración nueva:** `V<yyyyMMddHHmm>__identity_create_audit_logs.sql`.

### 0. Línea base

- Comprobar que la rama tiene el PR #101 y ejecutar la suite desde cero.
- Verificar: `./mvnw -B clean verify`.
- [x] Hecho

### 1. El evento `shared.AuditableAction`

- Ficheros: `shared/AuditableAction.java`, un `record` con `eventId`, `actorId`, `action`, `resourceType`, `resourceId`, `detail` y `occurredAt`.
  - El constructor compacto valida el criterio 4:
    - `eventId`, `action`, `resourceType` y `occurredAt` son obligatorios;
    - `action` y `resourceType` siguen `[A-Z][A-Z0-9_]*` y miden 64 caracteres como mucho;
    - `detail` mide 2000 como mucho.
  - `of(...)` genera el `eventId` con `UUID.randomUUID()`.
- Test que lo demuestra: `shared/AuditableActionTest` (unitario):
  - criterio 4: cada caso no válido lanza `IllegalArgumentException`;
  - `actorId`, `resourceId` y `detail` pueden ser `null`;
  - `of` da un `eventId` distinto cada vez.
- Verificar: `./mvnw -Dtest=AuditableActionTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. La tabla `audit_logs`, solo para añadir

- Ficheros:
  - la migración, con:
    - la tabla, las columnas y los nulos de la spec ("Datos");
    - `audit_logs_event_id_key` único;
    - los índices `(occurred_at desc, id desc)`, `(resource_type, resource_id)` y `(actor_id)`;
    - la función y el trigger `audit_logs_append_only`, que lanza un error en `UPDATE` y `DELETE`.
  - `identity/audit/AuditLog.java`:
    - entidad con `@Immutable` de Hibernate y constructor protegido;
    - se crea con `AuditLog.from(AuditableAction)` y no tiene métodos para cambiarla.
  - `identity/audit/AuditLogRepository.java`: `JpaRepository` y `JpaSpecificationExecutor`, para los filtros opcionales del paso 4.
- Test que lo demuestra: `identity/audit/AuditLogRepositoryIntegrationTest` (Testcontainers):
  - guarda y lee una entrada;
  - criterio 5: un `UPDATE` y un `DELETE` con `JdbcTemplate` lanzan una excepción que menciona el trigger;
  - dos filas con el mismo `event_id` violan `audit_logs_event_id_key`.
- Verificar: `./mvnw -Dtest=AuditLogRepositoryIntegrationTest test` y después `./mvnw -B verify` (con `validate`, la entidad tiene que coincidir con la migración).
- [x] Hecho

### 3. El listener: guardar cada evento una sola vez

- Ficheros: `identity/audit/AuditLogListener.java`.
  - `@ApplicationModuleListener` sobre `AuditableAction`: asíncrono, después del commit y en su propia transacción.
  - Guarda con una inserción nativa `insert ... on conflict (event_id) do nothing`. Así el mismo evento entregado dos veces deja una fila y el listener no falla.
- Test que lo demuestra: `identity/audit/AuditLogListenerIntegrationTest` (Testcontainers + Awaitility, como `UrbanContextIntegrationTest`):
  - criterio 1: publicar el evento en una transacción (`TransactionTemplate`) que se confirma deja la fila con todos sus campos;
  - criterio 2: si la transacción se deshace, no queda nada. Se comprueba con `await().during(...)`, sin `Thread.sleep`;
  - criterio 3: llamar dos veces al listener con el mismo evento deja una sola fila.
  - Criterio 12: `ModularityTests`. `identity` usa `shared.AuditableAction`, pero ningún tipo de `incidents` ni de `lifecycle`.
- Verificar: `./mvnw -Dtest='AuditLogListenerIntegrationTest,ModularityTests' test` y después `./mvnw -B verify`.
- [x] Hecho

### 4. La consulta `GET /api/v1/audit-logs`

- Ficheros:
  - `identity/web/AuditLogQuery.java`: un `record` con los filtros, `pageSize` (`@Min(1) @Max(100)`, 20 por defecto) y `pageToken`. Se enlaza con `@Valid @ModelAttribute`. Dos `@AssertTrue` cubren el criterio 10: un `resourceId` sin `resourceType` y un `from` posterior a `to`. Así el manejador de `shared` responde 422 `VALIDATION_ERROR` sin código nuevo. Si el manejador no tratara así un `@ModelAttribute` no válido, se para y se replantea.
  - `identity/audit/AuditLogQueryService.java`:
    - llama primero a `requireAnyRole(Role.ADMIN)`;
    - monta una `Specification` con los filtros que vengan y, si hay cursor, la condición `(occurredAt, id) < (cursor)`;
    - ordena por `occurredAt desc, id desc` y pide `pageSize + 1`;
    - devuelve `CursorPage.of(...)` con `PageCursor(occurredAt, id)`, como `IncidentService.findMine`. Un `pageToken` que no se puede leer da 400 `INVALID_PAGE_TOKEN` con `PageCursor.decode`.
  - `identity/web/AuditLogController.java` y `AuditLogEntryResponse.java`.
  - `docs/api/openapi.json`: se regenera con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`. El endpoint queda protegido con `bearerAuth`, sin anotación.
- Test que lo demuestra:
  - `identity/web/AuditLogControllerTest` (`@WebMvcTest`): 200 con la página; 422 en los casos del criterio 10 y con `pageSize` 0 y 101; 400 `INVALID_PAGE_TOKEN`; 401 y 403 con `thenThrow` (criterio 11).
  - `identity/audit/AuditLogQueryIntegrationTest` (Testcontainers, con entradas insertadas en el test y tokens emitidos con `JwtTokenService`):
    - criterio 8: el orden, también con el mismo instante (desempata por id), y recorrer todas las páginas sin huecos ni repetidas;
    - criterio 9: cada filtro y una combinación, con `from` incluido y `to` excluido;
    - criterio 11: 401 sin token, 403 como `OPERATOR` y 200 como `ADMIN`.
  - `OpenApiContractTest` con la instantánea regenerada.
- Verificar: `./mvnw -Dtest='AuditLogControllerTest,AuditLogQueryIntegrationTest,OpenApiContractTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 5. Los catálogos registran sus cambios

- Ficheros:
  - `identity/domain/Category.java` y `Department.java`: `rename`, `moveTo`, `activate` y `deactivate` devuelven `true` si cambian algo. Hoy no devuelven nada y nadie usa su resultado fuera de `CatalogAdminService`.
  - `identity/catalog/CatalogAdminService.java`:
    - recibe `ApplicationEventPublisher`;
    - en cada acción que cambia algo, publica `AuditableAction.of(currentUserId(), "CATEGORY_UPDATED", "CATEGORY", id, detalle, Instant.now())`, o la acción que toque;
    - el detalle lleva los campos que cambian (`Nombre: 'A' → 'B'. Departamento: 3 → 5`) y, al crear, el nombre y el departamento;
    - se publica después de guardar, para que un 409 o un 422 no dejen evento (y si la transacción se deshace, el listener no lo recibe).
- Test que lo demuestra:
  - `CatalogAdminServiceTest` (unitario, con `ApplicationEventPublisher` simulado):
    - criterio 6: cada acción publica una vez, con la acción, el recurso y el detalle esperados (valor anterior y nuevo en las ediciones);
    - criterio 7: dar de baja algo ya inactivo, reactivar algo activo o un `PATCH` con los mismos valores no publican; un 409 o un 422 tampoco.
  - `CatalogAdminIntegrationTest`, de punta a punta: renombrar un departamento como `ADMIN` deja, con Awaitility, una entrada `DEPARTMENT_UPDATED` con el id del administrador como actor. Las entradas que crean sus tests se quedan: `audit_logs` no admite `DELETE`, y ningún test cuenta todas las entradas.
- Verificar: `./mvnw -Dtest='CatalogAdminServiceTest,CatalogAdminIntegrationTest' test` y después `./mvnw -B verify`.
- [x] Hecho

### 6. Guía y documentación

- Ficheros:
  - `.agents/skills/backend-module/SKILL.md`, regla de eventos: cómo publicar `AuditableAction` desde otro módulo:
    - en el servicio y dentro de la transacción;
    - solo si la acción cambia algo;
    - acción y tipo en `MAYUSCULAS_SNAKE` con el prefijo del recurso;
    - el detalle, para que lo lea una persona.

    Ejemplo en `references/examples.md`. Después, `bash .agents/scripts/sync-claude.sh`.
  - `AGENTS.md`, "Estado de implantación": el registro de auditoría y cómo usarlo desde otro módulo.
  - `docs/specs/identity/deuda-tecnica.md`: nueva D-I2. Sin el registro JDBC del PR #82, un `AuditableAction` se puede perder si la aplicación se para entre el commit y el listener. Se resuelve con el #82.
  - `docs/specs/identity/005-roles-y-permisos/spec.md` y `plan.md`: quitar las menciones a la D-L3 y a `TransitionForbiddenException`, que ya no existen (PR #96).
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` (sin cambios pendientes después de añadirlos) y `./mvnw -B verify`.
- [x] Hecho

### 7. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a `develop`.
- Preparar el texto del PR con `Closes #44` y notas finales breves (para José: puede publicar `AuditableAction` desde `lifecycle`).

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 776, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-29)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterio 4 → `AuditableActionTest`
  - Criterio 5 → `AuditLogRepositoryIntegrationTest`
  - Criterios 1, 2 y 3 → `AuditLogListenerIntegrationTest`
  - Criterios 6 y 7 → `CatalogAdminServiceTest` y `CatalogAdminIntegrationTest`
  - Criterios 8 a 11 → `AuditLogControllerTest` y `AuditLogQueryIntegrationTest`
  - Criterio 12 → `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json` regenerado con `GET /api/v1/audit-logs`
- [x] `workspace.dsl` y ADR: no cambian (`workspace.dsl` ya dice que `identity` guarda la auditoría).

## ¿Qué haría fallar esto?

- **El trigger impide limpiar `audit_logs` en los tests:** ningún test borra filas de esa tabla. Los que necesitan una tabla vacía filtran por un recurso o un actor propios, o usan `@Transactional`, que deshace sin `DELETE`.
- **El listener es asíncrono:** los tests esperan con Awaitility, con un máximo de unos segundos, sin `Thread.sleep`.
- **Un evento mal formado que llega al listener:** no puede pasar, porque el constructor de `AuditableAction` ya lo rechaza al publicarlo (criterio 4).
- **`@ModelAttribute` con un `record`:** Spring lo enlaza por constructor. El paso 4 comprueba que un valor no válido da 422 con el manejador actual.
- **Los mismos tests de catálogo comparten la base de datos:** las entradas de auditoría que dejan no afectan a nadie. Ningún otro test cuenta las filas de `audit_logs`.

## Riesgos y notas

- Mientras el PR #82 no esté en `develop`, un evento se puede perder si la aplicación se para justo después del commit (deuda D-I2). Con el #82, el registro de Spring Modulith lo reenvía al arrancar, y el `on conflict do nothing` evita duplicados.
- `lifecycle` y los demás bloques publicarán `AuditableAction` en sus propias specs. Esta no toca su código.
- Cambios tras `spec-verifier`:
  - La ruta pasa a `/api/v1/audit-logs`, en plural, como pide ADR-0008 para los recursos (decisión de Ignacio).
  - `from` igual a `to` ya no es un error: el rango `[from, to)` queda vacío. Solo `from` posterior a `to` da 422, como dice el criterio 10.
  - `pageSize` declara `default: 20` en el contrato (`@Schema`).
  - Tests del criterio 7 que faltaban: un 401/403 no publica nada, y tampoco un 409 o un 422 en un `PATCH`.
  - La D-I2 recoge que `@EnableAsync` está en la configuración de `urbancontext`. La skill `backend-module` aclara que `identity` no escucha los eventos de dominio de otros módulos.
  - El paso 6 actualizó también, en `AGENTS.md` y en la skill, el estado de `@EnableAsync` (activo desde el PR #77) y del registro JDBC (PR #82): la guía decía que aún no estaban.
- Cambios tras `/code-review`:
  - El actor se lee una sola vez, al empezar cada acción (`requireAdmin()`): nada que dependa del token puede fallar después de guardar.
  - El cursor añade `occurredAt <= cursor`, que no cambia el resultado pero deja usar el índice desde el cursor.
  - Fuera los métodos del repositorio que solo usaban los tests (`findByEventId` y `countByEventId`). Los tests buscan con una `Specification`.
  - `AuditableAction` y la guía avisan de que un evento publicado fuera de una transacción se descarta.
  - El detalle de `updateCategory` se monta en orden, sin insertar en la posición 0.
  - Se deja como está:
    - **El 422 de validación antes del 401/403:** es lo que acepta la spec `identity/005` para toda la API.
    - **Mover `@EnableAsync` fuera de `urbancontext`:** es configuración de P5 y queda en la D-I2.
