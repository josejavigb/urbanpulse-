---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF03, RF04, RF26]
autor: Fernan
fecha: 2026-10-24
---

# 003 · Registrar incidencia con localización y precisión

Issue: #33

## Objetivo

Que un ciudadano registre una incidencia desde el navegador del móvil o del ordenador (ADR-0012) con título, descripción, posición y categoría opcional (RF03), y que la incidencia conserve quién la reporta, sus coordenadas, de dónde viene la posición y, cuando exista, su precisión (RF04). Al registrarla se publica `IncidentCreated` para que otros módulos la enriquezcan sin bloquear el alta (RF26, ADR-0004).

## Alcance

- Incluye:
  - Campos nuevos en `Incident`: `reporterId`, `locationSource` y `accuracyMeters`. La categoría sigue siendo el texto libre `category` (deuda D-04).
  - Enum `LocationSource` (`GPS`, `MAP`, `MANUAL`).
  - Regla: `accuracyMeters` es obligatoria si `locationSource = GPS` y debe ir vacía en los demás casos.
  - Obtener el `reporterId` del usuario actual a través de `identity` (ver "Dependencia con P1").
  - Comando propio de la fachada (`ReportIncidentCommand`) en lugar de recibir el DTO de `web/`.
  - Evento `IncidentCreated`, publicado dentro de la transacción del alta.
  - `IncidentResponse` ampliada con los campos nuevos.
  - Crear el registro de deuda técnica de P2, `docs/specs/incidents/deuda-tecnica.md`, con las entradas de las specs 001, 002 y 003.
- Fuera de alcance:
  - Pasar la categoría a `categoryId` del catálogo de P1 (issue #22): se hará cuando exista el catálogo (deuda D-04).
  - Dirección normalizada: sin geocodificador en la v1, `normalizedAddress` se queda vacía (deuda D-05).
  - Consumidores del evento (P4, P5) y el registro de publicaciones de Spring Modulith.
  - Control de roles (solo CITIZEN puede reportar): depende del mecanismo de seguridad de P1.
  - Listado y detalle con propiedad (spec 004) y adjuntos (spec 005).

## Dependencia con P1 (usuario actual)

`reporterId` sale del usuario autenticado, que es de `identity` (P1), y hoy `identity` no existe. ADR-0003 permite `incidents → identity`, pero no al revés, así que **no** se puede resolver con una interfaz definida en `incidents` que implemente `identity`.

Solución para no bloquear esta spec:
- Se usa una fachada mínima en el paquete raíz de `identity`: `CurrentUserService` con `Long currentUserId()` (la #22 la propone como ejemplo con otro nombre, `IdentityService`; la confirma o renombra el dueño de P1).
- Si cuando se implemente esta spec P1 ya la ha publicado, se usa la suya.
- Si no, este PR crea **solo** esa interfaz y una implementación provisional `DevCurrentUserService` que devuelve un id fijo configurable (`urbanpulse.dev.current-user-id`, por defecto `1`). Se declara en el PR y la revisa el dueño de P1, que la sustituirá por la real con el JWT (deuda D-06).
- Los tests de P2 simulan `CurrentUserService`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dada una petición válida con `locationSource = GPS` y `accuracyMeters = 12.5`, cuando se hace `POST /api/v1/incidents`, entonces responde **201** con `Location`, y el cuerpo trae `reporterId` igual al id del usuario actual, `locationSource = GPS`, `accuracyMeters = 12.5` y `status = REPORTED`.
2. Dada una petición válida con `locationSource = MAP` (o `MANUAL`) y sin `accuracyMeters`, cuando se crea, entonces responde **201** y `accuracyMeters` es `null` en la respuesta.
3. Dada una petición con `locationSource = GPS` y sin `accuracyMeters`, o con `accuracyMeters` negativa, cuando se crea, entonces responde con error de validación y no se guarda nada.
4. Dada una petición con `locationSource = MAP` o `MANUAL` y con `accuracyMeters`, cuando se crea, entonces responde con error de validación y no se guarda nada.
5. Dada una petición sin `locationSource` o con un valor que no es `GPS`, `MAP` ni `MANUAL`, cuando se crea, entonces responde con error y no se guarda nada.
6. Dada una petición con `category` (texto de hasta 100 caracteres), cuando se crea, entonces la respuesta trae esa `category`; dada una sin `category`, la respuesta la trae a `null`.
7. Cuando se registra una incidencia, entonces se publica exactamente un `IncidentCreated` con el `incidentId`, la latitud, la longitud y el `createdAt` de la incidencia guardada.
8. Cuando el guardado falla (la transacción se deshace), entonces el evento no llega a ningún consumidor de tipo `AFTER_COMMIT` (test con un listener de prueba).
9. Se mantienen los criterios de la spec 001 que siguen aplicando: validación de coordenadas y textos, `201` + `Location`, `GET /api/v1/incidents/{id}` con los campos nuevos, y 404 si no existe.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents` | CITIZEN (sin control hasta P1) | `IncidentCreateRequest` | 201 `IncidentResponse` + `Location` | Validación (400 hasta el manejador de P1; después 422 `VALIDATION_ERROR`) |
| GET | `/api/v1/incidents/{id}` | Autenticado (propiedad en la spec 004) | — | 200 `IncidentResponse` | 404 `INCIDENT_NOT_FOUND` |

```java
// incidents.web
public record IncidentCreateRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 5000) String description,
        @Size(max = 100) String category,                            // opcional; texto libre hasta que exista el catálogo (D-04)
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        @NotNull LocationSource locationSource,
        @PositiveOrZero Double accuracyMeters                         // obligatoria solo con GPS
) {}

// incidents (paquete raíz)
public enum LocationSource { GPS, MAP, MANUAL }

public record ReportIncidentCommand(
        String title, String description, String category,
        double latitude, double longitude,
        LocationSource locationSource, Double accuracyMeters) {}

public record IncidentResponse(
        Long id, Long reporterId, String title, String description, String category,
        Double latitude, Double longitude, LocationSource locationSource, Double accuracyMeters,
        String normalizedAddress, IncidentStatus status, String priority,
        Instant createdAt, Instant updatedAt) {}

public record IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt) {}

// IncidentService
public IncidentResponse create(ReportIncidentCommand command) { … }
```

> *Nota (spec `lifecycle/004`, #58): `priority` pasa de `String` a `IncidentPriority` (`LOW`, `MEDIUM`, `HIGH`, `URGENT`). En el JSON sigue siendo un texto o `null`.*

- La regla de `accuracyMeters` según `locationSource` se comprueba en el dominio (`Incident.report`), no solo en el DTO, para que valga también si otro módulo crea incidencias en el futuro. El controlador la traduce a error de validación.
- `IncidentResponse` añade `reporterId`, `locationSource` y `accuracyMeters`. Es un cambio de contrato: el frontend aún no lo consume.

Ejemplo para el frontend:

```http
POST /api/v1/incidents
Content-Type: application/json

{ "title": "Farola apagada", "description": "Calle Larios", "category": "alumbrado",
  "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP", "accuracyMeters": null }

HTTP/1.1 201 Created
Location: http://localhost:8080/api/v1/incidents/42

{ "id": 42, "reporterId": 1, "title": "Farola apagada", "description": "Calle Larios",
  "category": "alumbrado", "latitude": 36.7196, "longitude": -4.4214,
  "locationSource": "MAP", "accuracyMeters": null, "normalizedAddress": null,
  "status": "REPORTED", "priority": null,
  "createdAt": "2026-10-24T12:30:00Z", "updatedAt": "2026-10-24T12:30:00Z" }
```

## Eventos (ADR-0004)

- Publica: `incidents.IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt)`, un `record` en el paquete raíz, con `ApplicationEventPublisher` dentro de la transacción de `create`.
- Consume: ninguno.
- Los consumidores (P5 para el contexto urbano, P4 para duplicados) escucharán con `@ApplicationModuleListener` (Spring Modulith, ADR-0004): después del commit y en su propia transacción.
- Esta spec no activa `@EnableAsync` ni el registro JDBC de publicaciones, porque `IncidentCreated` aún no tiene consumidores: lo decide la primera spec que consuma un evento (deuda D-07). Mientras no haya consumidores, el 201 no depende de nadie; cuando los haya, esa spec debe activar `@EnableAsync` para que no lo retrasen (RF26).

## Datos (ADR-0005)

Migración nueva `V202610251137__incidents_add_reporter_and_location.sql` (la tabla se creó en `V202610250357__incidents_create_incidents.sql`, que no se toca). Tabla `incidents`:

| Columna | Cambio |
|---|---|
| `reporter_id` | nueva, `bigint`, no nula (sin FK: `users` aún no existe y entre módulos se guarda el id, ADR-0003) |
| `location_source` | nueva, `varchar(255)`, no nula, con `CHECK` (`GPS`, `MAP`, `MANUAL`) |
| `accuracy_meters` | nueva, `double precision`, nula, con `CHECK` (`>= 0`) |

La migración añade las columnas como nulas, rellena las incidencias ya guardadas (`reporter_id = 1`, el mismo id que `DevCurrentUserService`, y `location_source = 'MANUAL'`: deuda D-09) y después las hace no nulas. Por eso **no hace falta recrear la base de datos** si ya usa Flyway; la anterior a Flyway se recreó una vez con el PR #48 (`docker compose down -v`).

Con `ddl-auto: validate`, Hibernate no comprueba las `CHECK`: lo hace `DatabaseMigrationTest`, que también prueba el relleno de las filas anteriores.

## Impacto en otros módulos

- **P1 (identity):** P2 usa `identity.CurrentUserService.currentUserId()`. Si este PR la crea (ver "Dependencia con P1"), la revisa el dueño de P1.
- **P3 (lifecycle):** `IncidentResponse` gana campos; P3 la devuelve tal cual, sin cambios en su código.
- **P4 y P5:** pueden escuchar `IncidentCreated`.
- **Frontend:** contrato nuevo de `POST /api/v1/incidents` (ejemplo arriba).

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[CONFIRMADO]` `accuracyMeters` solo tiene sentido con GPS (es el radio de incertidumbre que da el navegador). Con `MAP` o `MANUAL` se rechaza si llega (criterio 4).
2. `[CONFIRMADO]` La categoría sigue como texto libre `category` hasta que P1 publique el catálogo (deuda D-04).
3. `[CONFIRMADO]` Fachada provisional de usuario actual según "Dependencia con P1" (deuda D-06).
4. `[CONFIRMADO]` `normalizedAddress` no se rellena ni se pide en la petición en la v1 (deuda D-05).
5. `[INFERIDO]` `@RecordApplicationEvents` (Spring Framework) sirve para comprobar el criterio 7 en Spring Boot 4; se verifica al implementar.

## Deuda técnica que introduce o mantiene esta spec

Se registra en `docs/specs/incidents/deuda-tecnica.md` (registro de P2).

| ID | Decisión | Revisar cuando |
|---|---|---|
| D-01 | Errores de validación con 400 y `@ResponseStatus` provisionales (se mantiene) | P1 fusione su manejador ProblemDetail |
| D-03 | Esquema sin Flyway: cerrada por el PR #48 (migraciones de `incidents`) | — |
| D-04 | Categoría como texto libre (`category`), no como id del catálogo | P1 publique el catálogo (#22): pasar a `categoryId` validado con `CategoryService` |
| D-05 | `normalizedAddress` vacía: RF04 pide dirección y no hay geocodificador | Se decida cómo cubrir la dirección (geocodificador, texto del ciudadano o capas de Málaga) |
| D-06 | `CurrentUserService` provisional con id fijo (`DevCurrentUserService`) | P1 implemente el usuario autenticado con JWT: sustituirla y borrar la provisional |
| D-07 | `IncidentCreated` sin consumidores, sin `@EnableAsync` y sin registro JDBC de publicaciones | La primera spec que consuma un evento |
| D-08 | `DevCurrentUserService` activo en todos los perfiles | Junto con D-06, o antes de desplegar fuera de local |
| D-09 | Incidencias anteriores a la 003 rellenadas con `reporter_id = 1` y `location_source = 'MANUAL'` | Antes de tener datos reales |

## Preguntas abiertas

Todas resueltas: el usuario actual, la categoría, la dirección y la precisión con `MAP`/`MANUAL` (supuestos 1–4). Ninguna bloquea el plan.
