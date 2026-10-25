---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF06]
autor: Fernan
fecha: 2026-10-25
---

# 004 · Consulta de una incidencia y listado de mis incidencias

Issue: #19 · Depende del PR #49 (spec 003)

## Objetivo

Que el ciudadano consulte el detalle, el estado y las fechas de sus incidencias, y la lista paginada de las que ha reportado (RF06), sin ver las de otras personas. Además, esta issue recoge en el ADR-0012 la decisión de que el frontend es una aplicación web React + Leaflet, que hoy el repo no refleja (ADR-0009 dice React Native).

## Alcance

- Incluye:
  - `GET /api/v1/incidents?reporter=me`: listado paginado por cursor de las incidencias del usuario actual.
  - Comprobación de propiedad en `GET /api/v1/incidents/{id}`: si la incidencia es de otra persona, 404, igual que si no existiera.
  - `IncidentSummary` para los elementos del listado.
  - Paginación por cursor reutilizable en el módulo `shared` (`CursorPage` y el códec del cursor `(createdAt, id)`), ver "Paginación".
  - Migración Flyway con el índice que necesita la paginación.
  - ADR-0012 (frontend web) en `proposed`, ADR-0009 → `superseded by 0012`, y alineación de los documentos que aún dicen React Native.
  - Registro de deuda técnica: columna "Se resuelve con" que enlaza cada deuda con su issue, y las entradas nuevas de esta spec.
- Fuera de alcance:
  - Que operadores y técnicos vean todas las incidencias: depende de los roles de P1 (#42). Hoy todo usuario se trata como ciudadano (deuda D-10).
  - Listado general con filtros para el personal: es RF07, de P4.
  - Historial de estados: lo sirve P3 (`GET /api/v1/incidents/{id}/status-changes`, #29) y lo combina el cliente. P2 no puede depender de `lifecycle` (ADR-0003).
  - Código del frontend.

## Diseño

### Propiedad sin romper a P3

`IncidentService.findById(id)` es API pública que usan otros módulos (P3 la necesita para operadores y técnicos), así que **no** se le añade la comprobación de propiedad. La propiedad se comprueba en un método aparte, que solo usa el controlador:

| Método de la fachada | Quién lo usa | Comprueba propiedad |
|---|---|---|
| `findById(Long id)` | Otros módulos | No |
| `findForCurrentUser(Long id)` | Controlador web | Sí: 404 si no existe o si es de otro |
| `findMine(int pageSize, String pageToken)` | Controlador web | Solo devuelve las del usuario actual |

### Paginación (ADR-0008)

- Orden: `createdAt` descendente y, a igualdad, `id` descendente. El `id` desempata dos incidencias creadas en el mismo instante; sin él, una podría saltarse o repetirse entre páginas.
- Página siguiente: filas con `(createdAt, id)` estrictamente menor que el de la última fila devuelta, comparando el par entero: `createdAt < c OR (createdAt = c AND id < i)`.
- Se piden `pageSize + 1` filas: si llegan más de `pageSize`, se devuelven `pageSize` y hay `nextPageToken`; si no, es la última página y `nextPageToken` es `null`.
- `nextPageToken`: opaco para el cliente. Codifica `(createdAt, id)` de la última fila en Base64 URL-safe. Un token que no se puede decodificar → 400.
- `pageSize`: por defecto 20; mínimo 1; máximo 100. Fuera de ese rango → 400.
- `CursorPage<T>(List<T> items, String nextPageToken)` y el códec del cursor son genéricos y viven en el paquete raíz de `shared` (ADR-0003: todos los módulos pueden depender de `shared`). P3 los necesita igual para el historial (#29). `shared` lo mantiene P1: se declara en el PR para que lo revise.

### Ruta del listado

`GET /api/v1/incidents?reporter=me`: sigue la convención de filtros de ADR-0008 y deja la puerta abierta al listado del personal. En esta spec, `reporter` es obligatorio y solo admite `me`; cualquier otro valor o su ausencia → 400.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un usuario con 25 incidencias, cuando pide `GET /api/v1/incidents?reporter=me` sin `pageSize`, entonces recibe 20, ordenadas de la más reciente a la más antigua, y un `nextPageToken` no nulo.
2. Cuando pide la página siguiente con ese `nextPageToken`, entonces recibe las 5 restantes, sin repetir ninguna de la primera página, y `nextPageToken = null`.
3. Dadas dos incidencias del usuario con el mismo `createdAt`, cuando se pagina con `pageSize = 1`, entonces aparecen las dos, una en cada página, en orden de `id` descendente.
4. El listado nunca incluye incidencias de otro usuario.
5. Dado `pageSize = 0`, `pageSize = 101`, un `pageToken` que no se puede decodificar, `reporter` distinto de `me` o sin `reporter`, entonces responde con error 400 (422 o `code` cuando exista el manejador de P1, D-01).
6. Dado un usuario sin incidencias, entonces recibe `items = []` y `nextPageToken = null`.
7. Dada una incidencia del usuario actual, `GET /api/v1/incidents/{id}` → 200; dada una de otro usuario → 404 con el mismo cuerpo que si no existiera, y el servidor deja un log de acceso denegado con el id de la incidencia y del usuario; dado un id que no existe → 404.
8. `IncidentService.findById` sigue devolviendo cualquier incidencia sin comprobar propiedad (no rompe a P3).
9. La migración crea el índice `(reporter_id, created_at desc, id desc)` y `DatabaseMigrationTest` lo comprueba.
10. Existe `docs/architecture/adrs/0012-frontend-web-react-typescript-con-leaflet.md` en `proposed`, ADR-0009 tiene `status: superseded by 0012`, el índice de ADR los refleja, y no queda ninguna mención a React Native como decisión vigente fuera de ADR-0009.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/incidents?reporter=me&pageSize=20&pageToken=…` | Autenticado (usuario provisional, D-06) | — | 200 `CursorPage<IncidentSummary>` | 400 (parámetros inválidos) |
| GET | `/api/v1/incidents/{id}` | Autenticado, dueño (sin roles hasta #42) | — | 200 `IncidentResponse` | 404 `INCIDENT_NOT_FOUND` (no existe o es de otro) |

```java
// incidents (paquete raíz)
public record IncidentSummary(Long id, String title, IncidentStatus status, String category,
                              Instant createdAt, Instant updatedAt) {}

// IncidentService
public IncidentResponse findForCurrentUser(Long id) { … }
public CursorPage<IncidentSummary> findMine(int pageSize, String pageToken) { … }

// shared (paquete raíz)
public record CursorPage<T>(List<T> items, String nextPageToken) {}
```

Ejemplo para el frontend:

```http
GET /api/v1/incidents?reporter=me&pageSize=2

HTTP/1.1 200 OK
{ "items": [
    { "id": 42, "title": "Farola apagada", "status": "VALIDATED", "category": "alumbrado",
      "createdAt": "2026-10-25T09:30:00Z", "updatedAt": "2026-10-25T10:02:00Z" },
    { "id": 37, "title": "Bache en la calzada", "status": "REPORTED", "category": null,
      "createdAt": "2026-10-24T18:11:00Z", "updatedAt": "2026-10-24T18:11:00Z" } ],
  "nextPageToken": "MjAyNi0xMC0yNFQxODoxMTowMFp8Mzc" }
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Migración nueva `V<yyyyMMddHHmm>__incidents_add_reporter_created_index.sql`: índice sobre `incidents (reporter_id, created_at desc, id desc)`. Sin columnas nuevas.

## Impacto en otros módulos

- **P3 (lifecycle):** `findById` no cambia. Puede reutilizar `CursorPage` y el cursor de `shared` en el historial (#29). Revisa: el dueño de P3.
- **P1 (shared):** se crea el paquete `shared` con `CursorPage` y el códec del cursor. Revisa: el dueño de P1.
- **Frontend:** contrato del listado y del detalle con propiedad (ejemplo arriba). Documentación del frontend alineada con el ADR-0012.
- **Todo el equipo:** el ADR-0012 cambia la decisión de frontend de ADR-0009; necesita 2 aprobaciones para pasar a `accepted`.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[CONFIRMADO]` El ADR-0012 se incluye en esta issue (el compañero de frontend no lo ha subido y las specs de P2 ya lo citan).
2. `[CONFIRMADO]` Ruta `GET /api/v1/incidents?reporter=me` (convención de filtros de ADR-0008), con `reporter` obligatorio y solo `me` en esta spec.
3. `[CONFIRMADO]` Una incidencia ajena da 404, igual que una inexistente, para no revelar qué ids existen (los ids son consecutivos). El log del servidor sí distingue el acceso denegado. 403 queda para acciones que el rol no permite, cuando P1 implemente los roles.
4. `[INFERIDO]` `pageSize` fuera de 1–100 da 400, en lugar de recortarlo en silencio al máximo.
5. `[INFERIDO]` Con `DevCurrentUserService` (id fijo para todos, D-06/D-08), en local todas las incidencias son del mismo usuario; la propiedad se prueba simulando `CurrentUserService` con usuarios distintos.
6. `[CONFIRMADO]` `CursorPage` y el códec del cursor van al paquete raíz de `shared`, declarados en el PR para que los revise P1.

## Deuda técnica que introduce esta spec

Se registra en `docs/specs/incidents/deuda-tecnica.md`, que además gana la columna "Se resuelve con" (D-01 → #40; D-04 → #43 y #22; D-06 y D-08 → #22 y #41; D-10 → #42).

| ID | Decisión | Revisar cuando |
|---|---|---|
| D-10 | Sin roles: operadores y técnicos no pueden ver incidencias ajenas por la API de P2 (reciben 404) | P1 implemente roles (#42): permitir al personal el detalle de cualquier incidencia |

## Preguntas abiertas

Todas resueltas (supuestos 1, 2, 3 y 6). Ninguna bloquea el plan.
