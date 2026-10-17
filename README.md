# UrbanPulse - backend

[![CI](https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml/badge.svg?branch=develop)](https://github.com/josejavigb/urbanpulse-/actions/workflows/ci.yml)

Base del proyecto: monolito simple con Spring Boot + PostgreSQL (asi lo pide el enunciado). Solo se anaden componentes nuevos cuando haya un problema real que lo justifique.

## Decisiones de esta base

- Estructura por capas (`controller/`, `service/`, `repository/`, `dto/`, `model/`), como se ha visto en clase.
- Persistencia con Postgres via Docker, para que todos arranquemos la base de datos igual.
- Seguridad minima por ahora: solo `spring-security-crypto` (hash de contrasenas) + JWT hecho a mano, sin el framework completo de Spring Security. Se puede migrar mas adelante sin rehacer el JWT si hace falta mas control de permisos.
- Packaging `jar` (no `war`, no hay vistas server-side).
- `ddl-auto: update` mientras estamos en desarrollo. Si da problemas con varias personas tocando entidades a la vez, pasar a una herramienta de migraciones (ej. Flyway).

## Arrancar en local

1. Levantar la base de datos:
   ```
   docker compose up -d
   ```
2. Arrancar la aplicacion (desde el IDE o):
   ```
   ./mvnw spring-boot:run
   ```
3. Swagger UI: http://localhost:8080/swagger-ui.html
4. Tests (necesitan Docker arrancado; levantan su propio PostgreSQL con Testcontainers):
   ```
   ./mvnw verify
   ```

En Windows, usa `mvnw.cmd` en lugar de `./mvnw`.

## Estructura

```
src/main/java/com/urbanpulse/backend/
  controller/   -> endpoints REST
  service/      -> logica de negocio
  repository/   -> acceso a datos (Spring Data JPA)
  dto/          -> objetos de entrada/salida (nunca exponer las entidades directamente)
  model/        -> entidades JPA (Incident ya incluida como base)
  config/       -> configuracion (OpenAPI, etc.)
  security/     -> JWT y utilidades de autenticacion
  exception/    -> manejo global de errores
```

Cada bloque anade sus entidades, repositorios, servicios y controllers dentro de estas mismas carpetas, siguiendo el reparto acordado.

## Arquitectura

- Modelo C4 (Structurizr): `docs/architecture/workspace.dsl`. Cómo verlo: `docs/architecture/README.md`.
- Decisiones (ADR): `docs/architecture/adrs/README.md`. Las que están en estado `proposed` se revisan en equipo antes de aceptarse.

## Trabajo con IA (Claude, ChatGPT/Codex, Gemini)

- Reglas comunes para cualquier asistente: `AGENTS.md`.
- Guía para el equipo (preparar la herramienta, prompts tipo, skills): `.agents/README.md`.
- Flujo de trabajo: spec, plan, build y test, con las specs en `docs/specs/`.
