---
status: accepted
date: 2026-10-03
---

# Fijar las convenciones de la API REST y generar el contrato OpenAPI desde el código

## Contexto

- Hay 5 bloques y un frontend trabajando en paralelo. La propuesta v12 pide que "los nombres de campos, fechas y rutas sean iguales para todos".
- Los apuntes comparan dos enfoques. *Design-first* permite trabajar en paralelo y con mocks, pero el contrato y el código pueden divergir. *Code-first* evita duplicar, pero el contrato llega tarde.
- La propuesta ya fija acciones de dominio con el estilo `POST /incidents/{id}:validate` y paginación por cursor (RF17).

## Opciones consideradas

1. Design-first puro: `openapi.yaml` escrito a mano y mantenido junto al código.
2. Code-first puro: OpenAPI generado por springdoc, sin control de cambios.
3. Code-first con el contrato acordado en la spec y una **instantánea versionada** del OpenAPI generado, verificada en CI.

## Decisión

Opción 3, con estas convenciones obligatorias:

| Tema | Convención |
|---|---|
| Base y versión | `/api/v1/...` |
| Recursos | Sustantivos en plural, kebab-case: `/api/v1/incidents`, `/api/v1/urban-assets` |
| Acciones de dominio | `POST /api/v1/incidents/{id}:validate` (también `:reject`, `:assign`), con cuerpo (`reason`…). **Nunca** `PATCH { "status": ... }` |
| JSON | camelCase. Mismo término para el mismo concepto en todos los módulos |
| Fechas | Instantes `Instant` en ISO-8601 UTC (`2026-10-03T10:30:00Z`), campos `...At`. Fechas civiles con `LocalDate` |
| Unidades | En el nombre del campo: `distanceMeters`, `radiusMeters`, `sizeBytes` |
| Listados | Cursor: `?pageSize=20&pageToken=...` devuelve `{ "items": [...], "nextPageToken": "..." }`. Token opaco, `pageSize` máximo 100. Filtros como query params |
| Creación | `201 Created` + cabecera `Location` |
| Errores | RFC 9457 Problem Details (`ProblemDetail` de Spring) + `code` (`MAYUSCULAS_SNAKE`) + `requestId` + `errors[]` por campo. 400 petición mal formada, 422 validación, 401, 403, 404, 409 transición no permitida o conflicto. Nunca se exponen excepciones internas |
| Trazabilidad | Cabecera `X-Request-ID`: un filtro de `shared` la genera o la propaga y la añade al MDC de los logs |
| Exposición | Siempre DTO (`record`); nunca entidades JPA |

Contrato:

- springdoc-openapi **3.x** (la 2.6 del `pom.xml` actual es para Spring Boot 3).
- La spec de cada funcionalidad incluye la tabla de endpoints y los DTO **antes** de implementar.
- Un test arranca la aplicación, descarga `/v3/api-docs` y lo compara con `docs/api/openapi.json`.
  - Si difieren, el test falla.
  - Un cambio intencionado se regenera y se sube al repositorio, y el diff del PR muestra el cambio de contrato.
- El frontend genera sus tipos TypeScript a partir de ese fichero (`openapi-typescript`). Mientras el endpoint no existe, usa mocks (MSW).

## Consecuencias

- (+) El código es la única fuente de verdad: no hay un YAML duplicado que mantener.
- (+) Un cambio de contrato no intencionado rompe el CI, lo que funciona como regresión de la API.
- (+) Los tipos del frontend siempre están sincronizados con el backend.
- (−) El contrato formal existe después de implementar, así que la spec tiene que fijar la tabla de endpoints antes.
- (−) Las rutas con `:` en el segmento (`{id}:validate`) se deben comprobar con un test MockMvc, porque el enrutado de Spring es sensible a ese patrón.
- (−) El endpoint que ya existe (`POST /api/incidents`) tiene que pasar a `/api/v1/incidents` y devolver `Location`.

## Verificación

- `OpenApiContractTest`: snapshot de `/v3/api-docs`.
- Tests web que comprueban códigos HTTP, `Location` y el formato ProblemDetail.
