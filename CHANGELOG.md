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

- `GET /api/v1/incidents/{id}`: consulta de una incidencia; responde `404` con `code` `INCIDENT_NOT_FOUND` si no existe.
- `IncidentService.changeStatus` para `lifecycle`: cambia el estado de una incidencia según la tabla de transiciones (`IncidentStatus.canTransitionTo`) y lanza `InvalidStatusTransitionException` (`INVALID_STATUS_TRANSITION`) si no está permitida.
- Registro de incidencias con quién la reporta (`reporterId`), origen de la posición (`locationSource`: `GPS`, `MAP` o `MANUAL`) y precisión (`accuracyMeters`, obligatoria solo con `GPS`) (RF03, RF04).
- Evento `IncidentCreated` al registrar una incidencia, publicado dentro de la transacción del alta para que otros módulos la enriquezcan sin bloquearla (RF26, ADR-0004).
- Fachada provisional `identity.CurrentUserService` con un usuario fijo configurable (`urbanpulse.dev.current-user-id`), hasta que P1 implemente el usuario autenticado (deuda D-06).

### Changed

- Plantillas de Issue unificadas (bug, funcionalidad y nueva tarea técnica) con títulos en Conventional Commits; reglas de Issue, `Closes`/`Refs` y CHANGELOG aclaradas en `AGENTS.md` y en la plantilla de PR.
- Alcance de la v1 actualizado: los mapas (RF08) dejan de estar excluidos, de acuerdo con el ADR-0009.
- Incidencias: el código pasa al módulo `incidents` (ADR-0003) y la API a `/api/v1/incidents`, con `201` + `Location` al crear, fechas `Instant` en UTC y validación de coordenadas y tamaños de texto (ADR-0008). Cambian columnas de `incidents`: recrea la base de datos local con `docker compose down -v`.
- `POST /api/v1/incidents` exige `locationSource` y `IncidentResponse` añade `reporterId`, `locationSource` y `accuracyMeters`. Hay columnas nuevas no nulas en `incidents`: recrea la base de datos local con `docker compose down -v`.
