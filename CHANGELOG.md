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
- CI: nuevo job `frontend`, que comprueba en cada PR y en cada push a `develop` y `main` que el frontend pasa el lint y compila.

### Changed

- Esquema de la base de datos con Flyway (ADR-0005): migración inicial de `incidents` y `ddl-auto: validate`. Recrea la base de datos local una vez con `docker compose down -v`. Spring Modulith (ADR-0003): `ModularityTests` comprueba en el CI las fronteras entre módulos, y `@ApplicationModuleListener` ya está disponible. Se borran las carpetas vacías `config/`, `exception/` y `security/`.
- Plantillas de Issue unificadas (bug, funcionalidad y nueva tarea técnica) con títulos en Conventional Commits; reglas de Issue, `Closes`/`Refs` y CHANGELOG aclaradas en `AGENTS.md` y en la plantilla de PR.
- Alcance de la v1 actualizado: los mapas (RF08) dejan de estar excluidos, de acuerdo con el ADR-0009.
- Incidencias: el código pasa al módulo `incidents` (ADR-0003) y la API a `/api/v1/incidents`, con `201` + `Location` al crear, fechas `Instant` en UTC y validación de coordenadas y tamaños de texto (ADR-0008). Cambian columnas de `incidents`: recrea la base de datos local con `docker compose down -v`.

### Fixed

- CI: un push a `develop` o `main` ya no cancela la ejecución del commit anterior, así que cada commit integrado tiene su resultado (y `main`, su `.jar`). En los PR se sigue cancelando la ejecución anterior.
