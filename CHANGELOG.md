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

- `GET /api/v1/incidents/{id}`: consulta de una incidencia del usuario actual (RF06). Responde `404` si no existe o si es de otro usuario, igual en los dos casos, y deja en el log el acceso denegado; el `code` `INCIDENT_NOT_FOUND` llegará en el cuerpo con el manejador ProblemDetail de P1 (deuda D-01). `IncidentService.findById`, que usan otros módulos, no comprueba la propiedad.
- `IncidentService.changeStatus` para `lifecycle`: cambia el estado de una incidencia según la tabla de transiciones (`IncidentStatus.canTransitionTo`) y lanza `InvalidStatusTransitionException` (`INVALID_STATUS_TRANSITION`) si no está permitida.
- Registro de incidencias con quién la reporta (`reporterId`), origen de la posición (`locationSource`: `GPS`, `MAP` o `MANUAL`) y precisión (`accuracyMeters`, obligatoria solo con `GPS`) (RF03, RF04).
- Evento `IncidentCreated` al registrar una incidencia, publicado dentro de la transacción del alta para que otros módulos la enriquezcan sin bloquearla (RF26, ADR-0004).
- Fachada provisional `identity.CurrentUserService` con un usuario fijo configurable (`urbanpulse.dev.current-user-id`), hasta que P1 implemente el usuario autenticado (deuda D-06).
- CI: nuevo job `frontend`, que comprueba en cada PR y en cada push a `develop` y `main` que el frontend pasa el lint y compila.
- `GET /api/v1/incidents?reporter=me`: listado de las incidencias del usuario actual, de la más reciente a la más antigua, paginado por cursor (`pageSize` de 1 a 100, 20 por defecto; `pageToken`/`nextPageToken` opacos), con el índice `(reporter_id, created_at desc, id desc)` (RF06).
- Paginación por cursor reutilizable en el módulo `shared` (`CursorPage` y el códec `PageCursor`), para cualquier módulo que pagine por `(createdAt, id)`.
- ADR-0012 (en propuesta): el frontend es una aplicación web React + TypeScript + Vite, mobile-first, con mapas Leaflet. Sustituye a ADR-0009.
- Adjuntos de una incidencia (RF05): `POST /api/v1/incidents/{id}/attachments` sube un fichero por petición (JPEG, PNG o MP4 según su contenido real, máximo 20 MB; 409 si la incidencia está rechazada o cerrada, 413 si es demasiado grande), `GET /api/v1/incidents/{id}/attachments` los lista paginados por cursor y `GET /api/v1/attachments/{attachmentId}/content` los descarga solo para el dueño de la incidencia (admite `Range`). Los ficheros se guardan fuera de la base de datos, en `URBANPULSE_STORAGE_PATH` (por defecto `./data/attachments`; ADR-0010).
- Comentarios de una incidencia (RF13), para que el ciudadano responda cuando se le solicita información: `POST /api/v1/incidents/{id}/comments` añade un comentario de texto (`body` obligatorio, no vacío ni solo espacios, de hasta 2000 caracteres; 409 si la incidencia está rechazada o cerrada) y `GET /api/v1/incidents/{id}/comments` los lista paginados por cursor, del más reciente al más antiguo. Solo el dueño de la incidencia puede comentar y listar; los comentarios no se editan ni se borran. Migración nueva de la tabla `comments`.

### Changed

- Esquema de la base de datos con Flyway (ADR-0005): migración inicial de `incidents` y `ddl-auto: validate`. Recrea la base de datos local una vez con `docker compose down -v`. Spring Modulith (ADR-0003): `ModularityTests` comprueba en el CI las fronteras entre módulos, y `@ApplicationModuleListener` ya está disponible. Se borran las carpetas vacías `config/`, `exception/` y `security/`.
- Plantillas de Issue unificadas (bug, funcionalidad y nueva tarea técnica) con títulos en Conventional Commits; reglas de Issue, `Closes`/`Refs` y CHANGELOG aclaradas en `AGENTS.md` y en la plantilla de PR.
- Alcance de la v1 actualizado: los mapas (RF08) dejan de estar excluidos, de acuerdo con el ADR-0012.
- Incidencias: el código pasa al módulo `incidents` (ADR-0003) y la API a `/api/v1/incidents`, con `201` + `Location` al crear, fechas `Instant` en UTC y validación de coordenadas y tamaños de texto (ADR-0008). Cambian columnas de `incidents`: recrea la base de datos local con `docker compose down -v`.
- `POST /api/v1/incidents` exige `locationSource` y `IncidentResponse` añade `reporterId`, `locationSource` y `accuracyMeters`. La migración `incidents_add_reporter_and_location` añade las columnas y rellena las incidencias ya guardadas (`reporter_id = 1`, `location_source = 'MANUAL'`): no hace falta recrear la base de datos si ya usa Flyway.
- Documentación del frontend alineada con ADR-0012 (`AGENTS.md`, skills `frontend-feature` y `testing`, `workspace.dsl` e índice de ADR); ADR-0009 pasa a `superseded by 0012`. El índice de ADR actualiza el estado de 0003, 0005 y 0007, y `workspace.json` se regenera con Structurizr.

### Fixed

- CI: un push a `develop` o `main` ya no cancela la ejecución del commit anterior, así que cada commit integrado tiene su resultado (y `main`, su `.jar`). En los PR se sigue cancelando la ejecución anterior.
