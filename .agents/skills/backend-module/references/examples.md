# Ejemplos de referencia (backend)

Esqueletos para copiar la **forma**, no el contenido. Las rutas de fichero usan la estructura de módulos de ADR-0003. Lo que depende de una ADR en propuesta está marcado. Se omiten los imports: Spring Boot 4 movió algunos paquetes, así que deja que el IDE los resuelva. Ante una duda de versión, consulta la [guía de migración a Boot 4](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide).

## 1. Acción de dominio con `:accion` (ADR-0008)

```java
// lifecycle/web/IncidentLifecycleController.java
@RestController
@RequestMapping("/api/v1/incidents")
class IncidentLifecycleController {

    private final StatusChangeService statusChanges;

    IncidentLifecycleController(StatusChangeService statusChanges) {
        this.statusChanges = statusChanges;
    }

    // Con motivo obligatorio, como todas las acciones de RF09 (spec lifecycle/001). Rol: OPERATOR.
    @PostMapping("/{id}:validate")
    IncidentResponse validate(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest body) {
        return statusChanges.validate(id, body.reason());
    }

    // Con motivo obligatorio: sin motivo, 422 VALIDATION_ERROR. Rol: OPERATOR.
    @PostMapping("/{id}:reject")
    IncidentResponse reject(@PathVariable Long id, @Valid @RequestBody StatusChangeRequest body) {
        return statusChanges.reject(id, body.reason());
    }
}

record StatusChangeRequest(@NotBlank @Size(max = 2000) String reason) {}
```

La forma sale de la spec `lifecycle/001`: `:start` y `:close` sin cuerpo; `:validate`, `:reject`, `:request-info`, `:resolve` y `:reopen` con `StatusChangeRequest`; todas devuelven `IncidentResponse`. El rol se comprueba con la fachada de `identity` (#42); `@PreAuthorize` solo si se acepta ADR-0007.

Comprueba con un test web que `POST /api/v1/incidents/7:validate` llega a este método (ADR-0008, consecuencias).

## 2. Transiciones en el dominio, no en el controlador

```java
// incidents/IncidentStatus.java (API pública: lifecycle la necesita)
public enum IncidentStatus {
    REPORTED, VALIDATED, REJECTED, ASSIGNED, IN_PROGRESS, RESOLVED, REOPENED, CLOSED;

    // Tabla de lifecycle/001 (spec incidents/002). Switch exhaustivo: un estado nuevo obliga a decidir sus salidas.
    public boolean canTransitionTo(IncidentStatus target) {
        return switch (this) {
            case REPORTED -> target == VALIDATED || target == REJECTED;
            case VALIDATED -> target == REJECTED || target == ASSIGNED;
            case ASSIGNED -> target == IN_PROGRESS;
            case IN_PROGRESS -> target == RESOLVED;
            case RESOLVED -> target == CLOSED || target == REOPENED;
            case REOPENED -> target == ASSIGNED;
            case REJECTED, CLOSED -> false;
        };
    }
}
```

## 3. Errores: excepción de dominio y ProblemDetail (lo mantiene P1 en `shared`)

La excepción base y el manejador ya existen (spec `identity/002`). Cada módulo solo escribe sus excepciones:

```java
// incidents/IncidentNotFoundException.java (API pública del módulo)
public class IncidentNotFoundException extends DomainException {   // com.urbanpulse.backend.shared.DomainException

    public IncidentNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "No existe la incidencia " + id);
    }
}
```

`shared.web.ApiExceptionHandler` (interno de `shared`, no lo uses desde otros módulos) la convierte en:

```json
{ "type": "about:blank", "title": "Not Found", "status": 404, "detail": "No existe la incidencia 7",
  "instance": "/api/v1/incidents/7", "code": "INCIDENT_NOT_FOUND", "requestId": "6f1c2b0e-..." }
```

El mismo manejador da 422 `VALIDATION_ERROR` con `errors[]` (`field`, `message`) para `@Valid` y las restricciones de los parámetros, 400 `MALFORMED_REQUEST` para lo que no se puede interpretar y 500 `INTERNAL_ERROR` sin detalles para cualquier excepción no prevista.

## 4. Publicar y consumir un evento (ADR-0004)

```java
// incidents/IncidentCreated.java (API pública)
public record IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt) {}

// incidents/IncidentService.java (fachada: API pública del módulo, ADR-0003)
@Transactional
public IncidentResponse create(CreateIncidentCommand command) {
    Incident saved = repository.save(Incident.report(command, clock));
    events.publishEvent(new IncidentCreated(saved.getId(), saved.getLatitude(), saved.getLongitude(), saved.getCreatedAt()));
    return IncidentResponse.from(saved);   // el 201 no espera a los listeners
}

// urbancontext/domain/IncidentEnrichmentListener.java
@Component
class IncidentEnrichmentListener {
    @ApplicationModuleListener   // después del commit, en su propia transacción (ADR-0004).
                                 // Ojo: sin @EnableAsync (aún no activado) se ejecuta en el hilo de la petición,
                                 // así que una fuente lenta retrasa la respuesta. Lo decide la primera spec con eventos.
    void on(IncidentCreated event) {
        enrichment.enrich(event.incidentId(), event.latitude(), event.longitude());
        // Si la fuente externa falla: guardar ExternalObservation con calidad degradada y NO relanzar (RF26).
        // Idempotente: si ya existe contexto para incidentId, no duplicar.
    }
}
```

## 5. Paginación por cursor (keyset)

```java
public record CursorPage<T>(List<T> items, String nextPageToken) {}
```

> **Cálculo y lógica para revisar a mano:**
>
> - Orden estable: `ORDER BY created_at DESC, id DESC`. El `id` desempata cuando dos filas tienen el mismo `created_at`.
> - Siguiente página: `WHERE (created_at, id) < (:lastCreatedAt, :lastId)`.
> - Se piden **`pageSize + 1`** filas. Si llegan `pageSize + 1`, hay más páginas: se devuelven `pageSize` y el token se construye con la última devuelta. Si llegan ≤ `pageSize`, `nextPageToken = null`.
> - Token = Base64URL de `"<createdAt ISO>|<id>"`. Es opaco para el cliente, pero hay que **validarlo** al decodificar: si es inválido, devolver 400.
> - Coste: con un índice `(created_at DESC, id DESC)`, cada página cuesta O(log n + pageSize), frente al O(offset + pageSize) de `OFFSET`.

## 6. Migración Flyway (ADR-0005)

```sql
-- src/main/resources/db/migration/V202610051030__incidents_create_incidents.sql
CREATE TABLE incidents (
    id               BIGSERIAL PRIMARY KEY,
    title            VARCHAR(200)     NOT NULL,
    description      TEXT,
    category_id      BIGINT,
    latitude         DOUBLE PRECISION NOT NULL,
    longitude        DOUBLE PRECISION NOT NULL,
    accuracy_meters  DOUBLE PRECISION,
    status           VARCHAR(20)      NOT NULL,
    reporter_id      BIGINT           NOT NULL,
    created_at       TIMESTAMPTZ      NOT NULL,
    updated_at       TIMESTAMPTZ      NOT NULL
);
CREATE INDEX idx_incidents_created_at_id ON incidents (created_at DESC, id DESC);
```

## 7. Exigir un rol en el servicio (spec `identity/005`)

```java
// lifecycle/StatusChangeService.java (fachada del módulo)
@Transactional
public IncidentResponse validate(Long incidentId) {
    currentUserService.requireAnyRole(Role.OPERATOR);   // 401 sin token, 403 FORBIDDEN sin el rol
    Long actorId = currentUserService.currentUserId();
    IncidentStatusTransition transition = incidentService.changeStatus(incidentId, IncidentStatus.VALIDATED);
    ...
}

// Rol y propiedad: primero el rol, después si es suya
public IncidentResponse reopen(Long incidentId, String reason) {
    currentUserService.requireAnyRole(Role.CITIZEN, Role.OPERATOR);
    if (currentUserService.currentUserRoles().contains(Role.CITIZEN)) {
        incidentService.findForCurrentUser(incidentId);   // 404 si no es suya
    }
    ...
}
```

En los tests, `@MockitoBean CurrentUserService` deja pasar `requireAnyRole` sin configurar nada. Para probar el 403: `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR)`. Si el servicio mira `currentUserRoles()`, como `reopen`, configúralo en el test: sin configurar devuelve un conjunto vacío y la comprobación de propiedad no se ejecutaría.

Un método que otro módulo llama desde un listener de eventos (sin petición HTTP) **no** lleva `requireAnyRole`: daría siempre 401.
