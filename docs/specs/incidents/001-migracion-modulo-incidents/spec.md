---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # habilitadora: no cierra ningún RF, prepara RF03–RF06, la integración con P3 y el frontend
autor: Fernan
fecha: 2026-10-24
---

# 001 · Migrar `Incident` al módulo `incidents` y alinearlo con ADR-0008

Issue: #14

## Objetivo

Mover el código actual de `Incident`, hoy organizado por capas, al módulo `incidents` (ADR-0003) y corregir lo que incumple las convenciones de la API (ADR-0008). Así P3, P4, P5 y el frontend tienen ya la ubicación, la API pública y las rutas definitivas de P2, y las specs siguientes parten de una base correcta.

Es la **primera tarea de P2** y bloquea cualquier otro código nuevo del bloque (`AGENTS.md`, "Estado de implantación").

## Alcance

- Incluye:
  - Mover `Incident`, `IncidentStatus`, `IncidentRepository`, `IncidentService`, `IncidentController`, `IncidentCreateRequest` e `IncidentResponse` a `com.urbanpulse.backend.incidents` con la estructura de ADR-0003 (ver "Estructura").
  - Ruta `/api/v1/incidents` y `201 Created` con cabecera `Location`.
  - `GET /api/v1/incidents/{id}`, para que `Location` apunte a un recurso que existe y lo puedan usar P3 y el frontend.
  - `Instant` (UTC) en lugar de `LocalDateTime` en `createdAt` y `updatedAt`.
  - Validación de entrada: rangos de latitud y longitud (ADR-0006, grados WGS84) y tamaños de texto alineados con las longitudes de columna.
  - Quitar el `@Setter` público de la entidad: se crea con un método de fábrica y el estado no se puede cambiar desde fuera.
  - `@Transactional` en el servicio.
  - Actualizar las referencias a la estructura por capas en `AGENTS.md` ("Mapa del repositorio" y "Estado de implantación") y en `README.md`, y la entrada en `CHANGELOG.md`.
  - Tests unitarios, web e integración de lo anterior (ADR-0011).
- Fuera de alcance (specs siguientes de P2):
  - `reporterId`, `accuracyMeters`, `locationSource` y `categoryId` (spec 003, RF03 y RF04).
  - Tabla de transiciones y `changeStatus` para P3 (spec 002).
  - Evento `IncidentCreated` (spec 003).
  - Listado "mis incidencias" y comprobación de propiedad (spec 004, RF06).
  - Adjuntos (spec 005) y comentarios (spec 006).
  - Migración Flyway y `ModularityTests`: llegan cuando P1 fusione su PR de build.
  - Control de roles: depende del mecanismo de seguridad de P1.
  - Proxy o CORS para el frontend: el proxy de Vite es del frontend (ADR-0012).

## Estructura (ADR-0003)

```
com.urbanpulse.backend.incidents/
├── IncidentService.java             API pública (fachada): create, findById
├── IncidentResponse.java            DTO que se intercambia con otros módulos (P3 lo devuelve tal cual)
├── IncidentStatus.java              enum: lo usa P3, por eso es público
├── IncidentNotFoundException.java   excepción de dominio con code INCIDENT_NOT_FOUND
├── web/
│   ├── IncidentController.java
│   └── IncidentCreateRequest.java
└── domain/
    ├── Incident.java
    └── IncidentRepository.java
```

- El nombre de la fachada es `IncidentService`, como en ADR-0003.
- Que `web/` y `domain/` sean internos es una regla de módulos (la verificará Spring Modulith), no de visibilidad Java: sus clases siguen siendo `public` porque el paquete raíz las usa.
- Al terminar no queda ninguna clase en `controller/`, `service/`, `repository/`, `dto/` ni `model/`; esas carpetas se borran.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dada una petición válida, cuando se hace `POST /api/v1/incidents`, entonces responde **201**, la cabecera `Location` termina en `/api/v1/incidents/{id}` con el id creado, y el cuerpo trae ese `id`, `status = REPORTED` y `createdAt` en ISO-8601 UTC (termina en `Z`).
2. Dada una incidencia recién creada, cuando se hace `GET` a la URL de su `Location`, entonces responde **200** con los mismos datos que devolvió la creación.
3. Dado un id que no existe, cuando se hace `GET /api/v1/incidents/{id}`, entonces responde **404** y el servicio ha lanzado `IncidentNotFoundException` con `code = INCIDENT_NOT_FOUND`.
4. Dada una petición con `latitude` fuera de [−90, 90], `longitude` fuera de [−180, 180] o alguna de las dos ausente, cuando se crea, entonces responde con error de validación (ver supuesto 2) y no se guarda nada.
5. Dada una petición con `title` vacío o de más de 200 caracteres, `description` de más de 5000 o `category` de más de 100, cuando se crea, entonces responde con error de validación y no se guarda nada.
6. Los límites son inclusivos: `latitude = 90`, `latitude = −90`, `longitude = 180` y `longitude = −180` son válidos.
7. Cuando se llama a la ruta antigua `POST /api/incidents`, entonces responde **404**: no quedan rutas duplicadas.
8. Dada una incidencia creada con el método de fábrica, entonces su estado es `REPORTED`, tiene `createdAt` y `updatedAt`, y la entidad no ofrece ningún método público para cambiar el estado (test unitario sin Spring).
9. El test de arranque existente (`BackendApplicationTest`, con Testcontainers) sigue en verde.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents` | CITIZEN (sin control hasta P1) | `IncidentCreateRequest` | 201 `IncidentResponse` + `Location` | Validación (ver supuesto 2) |
| GET | `/api/v1/incidents/{id}` | Autenticado (sin control hasta P1; la propiedad llega en la spec 004) | — | 200 `IncidentResponse` | 404 `INCIDENT_NOT_FOUND` |

```java
// incidents.web
public record IncidentCreateRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 5000) String description,
        @Size(max = 100) String category,            // texto libre provisional; lo sustituye categoryId en la spec 003
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {}

// incidents (paquete raíz)
public record IncidentResponse(
        Long id,
        String title,
        String description,
        String category,
        Double latitude,
        Double longitude,
        String normalizedAddress,
        IncidentStatus status,
        String priority,
        Instant createdAt,
        Instant updatedAt
) {}
```

> *Nota (spec `lifecycle/004`, #58): `priority` pasa de `String` a `IncidentPriority` (`LOW`, `MEDIUM`, `HIGH`, `URGENT`). En el JSON sigue siendo un texto o `null`.*

Ejemplo para el frontend:

```http
POST /api/v1/incidents
Content-Type: application/json

{ "title": "Farola apagada", "description": "Calle Larios", "category": null,
  "latitude": 36.7196, "longitude": -4.4214 }

HTTP/1.1 201 Created
Location: http://localhost:8080/api/v1/incidents/42

{ "id": 42, "title": "Farola apagada", "description": "Calle Larios", "category": null,
  "latitude": 36.7196, "longitude": -4.4214, "normalizedAddress": null,
  "status": "REPORTED", "priority": null,
  "createdAt": "2026-10-24T09:30:00Z", "updatedAt": "2026-10-24T09:30:00Z" }
```

## Eventos (ADR-0004)

- Publica: ninguno en esta spec. `IncidentCreated` llega con la spec 003.
- Consume: ninguno.

## Datos (ADR-0005)

Tabla `incidents`. No hay columnas nuevas; cambian estas:

| Columna | Antes | Después |
|---|---|---|
| `title` | `varchar(255)` | `varchar(200)`, no nulo |
| `description` | `text` | `varchar(5000)` |
| `category` | `varchar(255)` | `varchar(100)` |
| `created_at`, `updated_at` | `timestamp` (`LocalDateTime`) | `timestamp with time zone` (`Instant`) |

Sigue con `ddl-auto: update`, que es transitorio hasta que P1 añada Flyway. `update` no modifica columnas que ya existen, así que **cada persona debe recrear su base de datos local** (`docker compose down -v` y volver a arrancar). Los tests no se ven afectados, porque Testcontainers crea una base nueva en cada ejecución.

Cuando P1 añada Flyway, P2 escribirá la migración base de `incidents` con este esquema.

## Impacto en otros módulos

- **P3 (lifecycle):** importa `IncidentService`, `IncidentResponse` e `IncidentStatus` desde `com.urbanpulse.backend.incidents`. Revisa: el dueño de P3.
- **Frontend:** la ruta pasa de `/api/incidents` a `/api/v1/incidents`. Todavía no hay pantalla que la use; el contrato de arriba es el que debe consumir.
- **P1:** se añade la dependencia de test `spring-boot-starter-webmvc-test` (supuesto 3). Revisa: el dueño de P1.
- **P4, P5:** ninguno.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[INFERIDO]` Límites de texto: `title` 200, `description` 5000, `category` 100. Ningún documento los fija; se eligen holgados para un reporte desde el móvil y se pueden ajustar en revisión.
2. `[INFERIDO]` Mientras P1 no fusione su `@RestControllerAdvice` (`shared/error`), los errores de validación devuelven **400** con el cuerpo por defecto de Spring, y el 404 no lleva todavía `code` ni `requestId`. Los tests de 001 comprueban el código de estado y que no se persiste nada. Cuando llegue el handler, se actualizan esas aserciones a **422 `VALIDATION_ERROR`**.
3. `[INFERIDO]` En Spring Boot 4, `@WebMvcTest` y `@AutoConfigureMockMvc` están en el módulo `spring-boot-webmvc-test` (starter `spring-boot-starter-webmvc-test`, paquete `org.springframework.boot.webmvc.test.autoconfigure`), que no está en el `pom.xml`. Esta spec añade el starter con `scope test`. Comprobado en la documentación de Spring Boot 4.0; se confirma al compilar.
4. `[INFERIDO]` Spring Boot 4 usa Jackson 3, que serializa `Instant` en ISO-8601 por defecto. El criterio 1 lo comprueba.
5. `[INFERIDO]` Hibernate mapea `Instant` a `timestamp with time zone` en PostgreSQL. Se comprueba con los tests de integración.
6. `[CONFIRMADO]` `IncidentResponse` vive en el paquete raíz porque P3 lo devuelve tal cual (spec `lifecycle/001`, contrato). `IncidentCreateRequest` es interno (`web/`).

## Preguntas abiertas

Ninguna bloquea el plan. Lo que depende de otros bloques queda registrado fuera de esta spec:

| # | Pregunta | Estado | Dónde se sigue |
|---|---|---|---|
| 1 | ¿Cuándo llega `shared/error` (`@RestControllerAdvice`, `DomainException`, `X-Request-ID`)? | Depende de P1. Mientras tanto aplica el supuesto 2. Si llega antes que este PR, los criterios 3 a 5 comprueban el `code` desde el principio | Issue de P1 `feat(shared): manejador problemdetail y excepción de dominio` |
| 2 | ¿Le vale a P3 `IncidentResponse` en el paquete raíz de `incidents`? | Resuelta: sí (supuesto 6) | — |
