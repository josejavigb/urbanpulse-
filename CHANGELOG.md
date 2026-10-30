# Changelog

Todos los cambios relevantes de UrbanPulse se anotan en este fichero.

El formato sigue [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y el proyecto se versiona según [Semantic Versioning](https://semver.org/lang/es/).

Cada entrada va bajo la categoría que le corresponde, y una categoría solo aparece si tiene entradas:

- **Added** para funcionalidad nueva.
- **Changed** para cambios en funcionalidad que ya existía.
- **Deprecated** para lo que se va a retirar.
- **Removed** para lo que ya se ha retirado.
- **Fixed** para arreglos de errores.
- **Security** para vulnerabilidades.

## [Unreleased]

### Added

- P5: mapa contextual de Málaga con permiso común en el servicio, actor resuelto antes del acceso, auditoría de asociaciones bajo INCIDENT y tipos derivados del OpenAPI general; sin modificar sesión o navegación ajenas (RF22, RF24).
- Notificaciones en la app (RF14, spec `lifecycle/003`): el ciudadano recibe un aviso cuando su incidencia cambia de estado o le piden información (con el motivo), salvo de los cambios que hace él mismo, y el operador que pidió información, cuando el dueño responde con un comentario. Los avisos los crean listeners asíncronos después del commit, así que la acción no espera; un evento repetido no duplica el aviso (clave única por evento y destinatario). `GET /api/v1/notifications` lista las del usuario, de la más reciente a la más antigua y paginadas por cursor, y `POST /api/v1/notifications/{id}:read` marca una como leída (idempotente; `404` `NOTIFICATION_NOT_FOUND` si no es suya). Eventos nuevos `InformationRequested` (`lifecycle`, al solicitar información) y `CommentAdded` (`incidents`, al comentar; cierra la deuda D-21). Migración nueva `notifications`. Sin el registro JDBC de eventos (PR #82), un aviso cuyo listener falla no se reenvía (deuda D-L10).
- Ciclo de vida de una incidencia (RF09, RF12, spec `lifecycle/001`): `POST /api/v1/incidents/{id}:validate`, `:reject`, `:request-info`, `:start`, `:resolve`, `:close` y `:reopen`, con el rol de cada acción (`403` `FORBIDDEN` si no corresponde) y el motivo obligatorio salvo en `:start` y `:close` (`422` `VALIDATION_ERROR` si falta; en `:resolve` es la nota de resolución). Una transición no permitida responde `409` `INVALID_STATUS_TRANSITION`. Cada cambio queda en el historial `GET /api/v1/incidents/{id}/status-changes`, del más reciente al más antiguo y paginado por cursor, que ve el personal y el ciudadano dueño. Las transiciones reales publican el evento `IncidentStatusChanged`; "solicitar información" no. Migración nueva `status_changes`. Hasta la spec 002, `:resolve` admite cualquier `TECHNICIAN`.
- Registro de auditoría (RF18, spec `identity/008`): cualquier módulo deja constancia de un cambio relevante publicando el evento común `shared.AuditableAction`, e `identity` lo guarda en `audit_logs` después del commit, una sola vez por evento. La tabla solo admite añadir filas (un trigger rechaza `UPDATE` y `DELETE`). `GET /api/v1/audit-logs`, solo para `ADMIN`, lo consulta de lo más reciente a lo más antiguo, paginado por cursor y con filtros por recurso, actor y fechas. La administración de categorías y departamentos ya registra sus cambios. Mientras no llegue el registro JDBC de eventos (PR #82), una entrada se puede perder si la aplicación se para justo después de la acción (deuda D-I2).
- Spec `lifecycle/002` (borrador, RF11): `POST /api/v1/incidents/{id}:assign` del operador, con `departmentId` y `reason` obligatorios (`422` `INVALID_DEPARTMENT` si el departamento no existe o está inactivo), para `VALIDATED → ASSIGNED`, `REOPENED → ASSIGNED` y la reasignación en `ASSIGNED`. Entidad `Assignment` con una sola asignación activa por incidencia; el técnico que hace `:start` queda guardado y solo él puede hacer `:resolve`. `GET /api/v1/incidents/{id}/assignments` devuelve al personal el historial de asignaciones, del más reciente al más antiguo y paginado por cursor, y `AssignmentService.incidentIdsAssignedTo(departmentId)` da a `search` las incidencias con asignación activa de un departamento. Todavía no hay código que lo use.
- Contrato de la API (ADR-0008, spec `identity/007`): `OpenApiContractTest` compara `/v3/api-docs` con la instantánea `docs/api/openapi.json` en cada `verify`, también en el CI. Quien cambie la API la regenera con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y la sube en el PR. El contrato declara el título `UrbanPulse API`, la versión `v1` y la seguridad `bearerAuth` (JWT) en todos los endpoints salvo los públicos (`@SecurityRequirements`), así que Swagger UI ya permite probar los endpoints protegidos con el botón "Authorize".
- P5: contexto por evento asíncrono con fotografía de territorio, activos candidatos y calidad de fuentes; selección explícita de activo en la API Java (RF21–RF24, RF26). Los tests simulan CurrentUserService para ser compatibles con JWT de P1.

- P5: catálogos municipales WGS84 de áreas y activos, con importación transaccional y trazabilidad de fuentes (RF21–RF23).

- P5: prefiltro geográfico conservador y pertenencia a polígonos territoriales con huecos (RF21, RF22).

- Utilidades geográficas de P5: validación de coordenadas WGS84 y cálculo de distancias Haversine en metros (RF22, ADR-0006).
- `GET /api/v1/incidents/{id}`: consulta de una incidencia del usuario actual (RF06). Responde `404` si no existe o si es de otro usuario, igual en los dos casos, y deja en el log el acceso denegado; el `code` `INCIDENT_NOT_FOUND` llegará en el cuerpo con el manejador ProblemDetail de P1 (deuda D-01). `IncidentService.findById`, que usan otros módulos, no comprueba la propiedad.
- `IncidentService.changeStatus` para `lifecycle`: cambia el estado de una incidencia según la tabla de transiciones (`IncidentStatus.canTransitionTo`) y lanza `InvalidStatusTransitionException` (`INVALID_STATUS_TRANSITION`) si no está permitida.
- Registro de incidencias con quién la reporta (`reporterId`), origen de la posición (`locationSource`: `GPS`, `MAP` o `MANUAL`) y precisión (`accuracyMeters`, obligatoria solo con `GPS`) (RF03, RF04).
- Evento `IncidentCreated` al registrar una incidencia, publicado dentro de la transacción del alta para que otros módulos la enriquezcan sin bloquearla (RF26, ADR-0004).
- Fachada provisional `identity.CurrentUserService` con un usuario fijo configurable (`urbanpulse.dev.current-user-id`), hasta que P1 implemente el usuario autenticado (deuda D-06).
- CI: nuevo job `frontend`, que comprueba en cada PR y en cada push a `develop` y `main` que el frontend pasa el lint y compila.
- `GET /api/v1/incidents?reporter=me`: listado de las incidencias del usuario actual, de la más reciente a la más antigua, paginado por cursor (`pageSize` de 1 a 100, 20 por defecto; `pageToken`/`nextPageToken` opacos), con el índice `(reporter_id, created_at desc, id desc)` (RF06).
- Paginación por cursor reutilizable en el módulo `shared` (`CursorPage` y el códec `PageCursor`), para cualquier módulo que pagine por `(createdAt, id)`.
- ADR-0012 (aceptado): el frontend es una aplicación web React + TypeScript + Vite, mobile-first, con mapas Leaflet. Sustituye a ADR-0009.
- Errores en ProblemDetail (ADR-0008, spec `identity/002`): todos los errores de la API llevan `code` y `requestId`, y la validación, `errors[]`. Las excepciones de dominio extienden `shared.DomainException`. Un error no previsto responde 500 `INTERNAL_ERROR` sin detalles internos.
- Registro e inicio de sesión (RF01, spec `identity/003`): `POST /api/v1/auth/register` crea siempre una cuenta de ciudadano y `POST /api/v1/auth/login` devuelve un JWT de 1 h firmado con `JWT_SECRET` (ADR-0001). `GET /api/v1/users/me` devuelve el usuario del token. Contraseñas con BCrypt. Con el perfil `dev` hay un usuario de ejemplo por rol (`docs/deployment.md`).
- Roles por acción (RF02, spec `identity/005`): `CurrentUserService.requireAnyRole(Role...)` exige un rol al empezar una acción del servicio y responde 403 `FORBIDDEN` (`identity.ForbiddenException`, el 403 común de todos los módulos) si el usuario no lo tiene; `ADMIN` no hereda los demás roles. Guía en las skills `backend-module` y `testing`.
- Fachada de `identity` para los demás módulos: `CurrentUserService.currentUserRoles()` devuelve los roles del token (issue #22), y `CatalogService` (`departmentOf(categoryId)` y `departmentExists(departmentId)`) existe ya como firma, sin departamentos hasta el issue #43 (deuda D-I1).
- Catálogo de categorías (RF03, spec `identity/004`): la migración `identity_create_categories` crea una lista inicial de 8 categorías en todos los entornos. `GET /api/v1/categories` las devuelve ordenadas por nombre; es público y no va paginado. `CatalogService.categoryExists(categoryId)` permite a otros módulos validar una categoría.
- Departamentos y administración de los catálogos (RF11, RF07 y RF03, spec `identity/006`): la migración `identity_create_departments` crea 6 departamentos y asigna uno a cada categoría. `GET /api/v1/departments` y `GET /api/v1/departments/{id}` son públicos, igual que el nuevo `GET /api/v1/categories/{id}`; `includeInactive=true` en los listados es solo para `ADMIN`. El `ADMIN` crea, edita, da de baja y reactiva categorías y departamentos (`POST`, `PATCH`, `:deactivate` y `:activate`). Un departamento con categorías activas no se puede dar de baja (`409` `DEPARTMENT_IN_USE`). `CatalogService.departmentOf` y `departmentExists` son reales (deuda D-I1 cerrada).
- Cabecera `X-Request-ID` en todas las respuestas: se propaga la del cliente si es válida o se genera una, y aparece en cada línea de log.

### Changed

- Instrucciones de `.agents` alineadas con la spec `lifecycle/001` (ejemplos de `:validate` y decisiones del ciclo de vida) y con el estado del frontend (`npm test` solo cuando se configure Vitest).
- Spec `lifecycle/001`: el historial de cambios de estado (`GET /api/v1/incidents/{id}/status-changes`) responde `CursorPage<StatusChangeResponse>` del más reciente al más antiguo y también lo consulta `ADMIN`; el motivo de rechazar, solicitar información y reabrir admite hasta 2000 caracteres. Todavía no hay código que lo use.
- Spec `lifecycle/001` revisada (RF09, RF11, RF12): `:validate` y `:resolve` reciben `StatusChangeRequest` con motivo obligatorio (en `:resolve`, la nota de resolución); sin él, `422` `VALIDATION_ERROR`. La asignación pasa a `:assign` del operador (spec 002), con reasignación solo desde `ASSIGNED`, y solo resuelve el técnico que aceptó la incidencia con `:start`. El cierre por plazo pasa a la spec 006. Los ejemplos de las skills `backend-module` y `testing` se alinean. Todavía no hay código que lo use.
- Spec `lifecycle/003` revisada (RF14): los listeners de `Notification` son idempotentes, con una clave única por evento y destinatario (`event_key`, `recipient_id`), y usan siempre el `actorId` del evento. Solo avisan los comentarios del dueño de la incidencia (D-18 de `incidents`). `@EnableAsync` ya está activo (#77) y el registro JDBC llega con la #82. Todavía no hay código que lo use.
- Catálogo de categorías (spec `identity/006`): `CategoryResponse` gana `departmentId` y `active`, y `GET /api/v1/categories` solo devuelve las activas. `CatalogService.categoryExists` da `false` para una categoría dada de baja. Los nombres de categorías y departamentos son únicos sin distinguir mayúsculas.
- Esquema de la base de datos con Flyway (ADR-0005): migración inicial de `incidents` y `ddl-auto: validate`. Recrea la base de datos local una vez con `docker compose down -v`. Spring Modulith (ADR-0003): `ModularityTests` comprueba en el CI las fronteras entre módulos, y `@ApplicationModuleListener` ya está disponible. Se borran las carpetas vacías `config/`, `exception/` y `security/`.
- Plantillas de Issue unificadas (bug, funcionalidad y nueva tarea técnica) con títulos en Conventional Commits; reglas de Issue, `Closes`/`Refs` y CHANGELOG aclaradas en `AGENTS.md` y en la plantilla de PR.
- Alcance de la v1 actualizado: los mapas (RF08) dejan de estar excluidos, de acuerdo con el ADR-0012.
- Incidencias: el código pasa al módulo `incidents` (ADR-0003) y la API a `/api/v1/incidents`, con `201` + `Location` al crear, fechas `Instant` en UTC y validación de coordenadas y tamaños de texto (ADR-0008). Cambian columnas de `incidents`: recrea la base de datos local con `docker compose down -v`.
- `POST /api/v1/incidents` exige `locationSource` y `IncidentResponse` añade `reporterId`, `locationSource` y `accuracyMeters`. La migración `incidents_add_reporter_and_location` añade las columnas y rellena las incidencias ya guardadas (`reporter_id = 1`, `location_source = 'MANUAL'`): no hace falta recrear la base de datos si ya usa Flyway.
- Contrato: todos los endpoints de `incidents` piden `Authorization: Bearer <token>` y sin él responden `401` `UNAUTHENTICATED` (o `INVALID_TOKEN` si el token no vale). `CurrentUserService` lee el usuario del token y se borra `DevCurrentUserService`, el usuario fijo provisional (deudas D-06 y D-08 cerradas).
- El backend necesita la variable de entorno `JWT_SECRET` (al menos 32 bytes) para arrancar. Los tests usan su propio valor, así que el CI no la necesita.
- Contrato de errores: la validación (cuerpo y parámetros) pasa de `400` a `422` `VALIDATION_ERROR`. `400` queda para las peticiones que no se pueden interpretar (`MALFORMED_REQUEST`) y para `INVALID_PAGE_TOKEN`. Las 6 excepciones de `incidents` y `PageCursor.InvalidPageTokenException` mantienen su estado y su `code` (deuda D-01 cerrada).
- Documentación del frontend alineada con ADR-0012 (`AGENTS.md`, skills `frontend-feature` y `testing`, `workspace.dsl` e índice de ADR); ADR-0009 pasa a `superseded by 0012`. El índice de ADR actualiza el estado de 0003, 0005 y 0007, y `workspace.json` se regenera con Structurizr.
- Convención de deuda técnica en `AGENTS.md`: cada módulo registra en `docs/specs/<modulo>/deuda-tecnica.md` (opcional) las decisiones provisionales que habrá que revisar.

### Fixed

- P5: los conflictos simultáneos al seleccionar un activo se traducen a 409 `URBAN_CONTEXT_CONFLICT`; pruebas de eventos duplicados concurrentes sin duplicar fotografías ni observaciones.

- P5: validación estricta de elementos Feature e identificadores/nombres GeoJSON; pruebas de MultiPolygon, huecos, duplicados y conservación del catálogo ante fallos de guardado.

- P5: publicaciones durables con Spring Modulith JDBC y recuperación del contexto pendiente tras reiniciar, sin duplicar observaciones (RF26, ADR-0004).

- Los usuarios de ejemplo del perfil `dev` pasan de una migración con versión al callback de Flyway `db/seed/afterMigrate.sql`: ya no quedan en el historial de migraciones, así que se puede arrancar con y sin `dev` sobre la misma base de datos. Si tu base de datos arrancó con `dev` antes de este cambio, recréala una vez con `docker compose down -v` y haz `./mvnw clean`.
- Swagger UI no cargaba la definición de la API (`/v3/api-docs` respondía 500 por un `NoSuchMethodError`): `springdoc-openapi` pasa de 2.6.0, hecho para Spring Boot 3, a 3.0.3, la versión para Spring Boot 4.0.
- CI: un push a `develop` o `main` ya no cancela la ejecución del commit anterior, así que cada commit integrado tiene su resultado (y `main`, su `.jar`). En los PR se sigue cancelando la ejecución anterior.
- Incidencias: dos cambios de estado simultáneos sobre la misma incidencia ya no se pisan (spec `incidents/007`, deuda D-02). `IncidentService.changeStatus` lee la incidencia con bloqueo de fila: el segundo cambio espera al primero y recibe el `409` `INVALID_STATUS_TRANSITION` si ya no procede, o `409` `INCIDENT_LOCKED` si la espera pasa de 3 s (`urbanpulse.incidents.lock-timeout`). Nueva lectura con bloqueo `IncidentService.findByIdForUpdate` para `lifecycle`. Sin cambios en los endpoints de `incidents`.
