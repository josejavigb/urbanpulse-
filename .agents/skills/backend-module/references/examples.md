# Ejemplos de referencia (backend)

Esqueletos para copiar la **forma**, no el contenido. Las rutas de fichero usan la estructura de módulos de ADR-0003. Se omiten los imports: Spring Boot 4 movió algunos paquetes, así que deja que el IDE los resuelva. Ante una duda de versión, consulta la [guía de migración a Boot 4](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide).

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

La forma sale de las specs `lifecycle/001`, `016` y `027`: `:start` y `:confirm` sin cuerpo; `:validate`, `:reject`, `:request-info`, `:resolve`, `:return`, `:close` y `:reopen` con `StatusChangeRequest`; todas devuelven `IncidentResponse`. El rol se comprueba en el servicio con `CurrentUserService.requireAnyRole(...)`; sin `@PreAuthorize`, porque ADR-0007 está rechazado.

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
            case IN_PROGRESS -> target == RESOLVED || target == ASSIGNED;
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
public record IncidentCreated(Long incidentId, double latitude, double longitude, Instant createdAt,
                              UUID incidentUuid, Long categoryId) {}

// incidents/IncidentService.java (fachada: API pública del módulo, ADR-0003)
@Transactional
public IncidentResponse create(CreateIncidentCommand command) {
    Incident saved = repository.save(Incident.report(command, clock));
    events.publishEvent(new IncidentCreated(saved.getId(), saved.getLatitude(), saved.getLongitude(),
            saved.getCreatedAt(), saved.getUuid(), saved.getCategoryId()));
    return IncidentResponse.from(saved);   // el 201 no espera a los listeners
}

// urbancontext/domain/IncidentEnrichmentListener.java
@Component
class IncidentEnrichmentListener {
    @ApplicationModuleListener   // después del commit, en su propia transacción y asíncrono (ADR-0004,
                                 // @EnableAsync activo desde el PR #77): una fuente lenta no retrasa la respuesta.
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

## 8. Dejar constancia de una acción en el registro de auditoría (RF18, spec `identity/008`)

```java
// lifecycle/PriorityService.java (o el servicio de tu bloque que hace el cambio)
@Transactional
public IncidentResponse changePriority(Long incidentId, Priority priority, String reason) {
    currentUserService.requireAnyRole(Role.OPERATOR);
    Long actorId = currentUserService.currentUserId();
    Priority previous = ...;                               // el valor anterior, antes de cambiarlo
    if (previous == priority) {
        return ...;                                        // no cambia nada: no se audita
    }
    ...                                                    // el cambio y su guardado
    UUID incidentUuid = incidentService.uuidOf(incidentId); // ADR-0018: el UUID estable de la incidencia
    events.publishEvent(AuditableAction.of(actorId, "INCIDENT_PRIORITY_CHANGED", "INCIDENT", incidentId,
            previous + " → " + priority + ". Motivo: " + reason, Instant.now())
            .withIncident(incidentUuid));                  // si la acción es sobre una incidencia (spec shared/005)
    return ...;
}
```

- Se publica **después** de guardar y dentro de la transacción: si la acción falla o se deshace, no queda entrada.
- `AuditableAction` valida al construirse (códigos en `MAYUSCULAS_SNAKE` de 64 caracteres como mucho, detalle de 2000 como mucho): un error ahí es de programación y lo detectan tus tests.
- Si la acción es sobre una incidencia, añade su UUID con `withIncident(uuid)`; si cambia su estado, también `withStatusChange(origen, destino)` (los dos estados en `MAYUSCULAS_SNAKE`, por ejemplo `"REPORTED"`, `"VALIDATED"`). Los usa el servicio de auditoría (DD-003, spec `shared/005`) y los enseña `/audit-logs`: no los repitas en el detalle (spec `lifecycle/027`). Al unir o separar, el UUID de la otra incidencia va en `withRelatedIncident(uuid)` (spec `lifecycle/030`).
- En los tests del servicio, comprueba con `verify(events).publishEvent(...)` que se publica, y que no se publica si la acción no cambia nada.

## 9. Entregar un evento a otro servicio (spec shared/004)

El listener del dueño de cada destino construye el sobre y llama al cliente común. Si termina bien, la publicación se completa; si lanza (`DeliveryUnavailableException`), queda pendiente y el reenvío periódico lo vuelve a intentar con el mismo `eventId`.

```java
@Component
class AuditDeliveryListener {

    private final ServiceDeliveryClient client;
    private final UserDirectory users;

    @ApplicationModuleListener
    void on(AuditableAction action) {
        EventEnvelope.Actor actor = action.actorId() == null ? null : new EventEnvelope.Actor(action.actorId(),
                users.roleOf(action.actorId()).map(Role::name).orElse(null),
                users.nameOf(action.actorId()).orElse(null));
        client.deliver("audit", new EventEnvelope(action.eventId(), action.action(), 1, action.occurredAt(),
                action.incidentUuid(), actor, Map.of("detail", action.detail())));
    }
}
```

- El `eventId` es el del evento, nunca uno nuevo en cada intento: el receptor descarta los repetidos por él.
- No metas en el sobre ni en el log datos que el receptor no necesite; el cliente nunca escribe el `incidentUuid` en el log.
- En los tests, simula `ServiceDeliveryClient` con `@MockitoBean`, o usa un receptor simulado como `FakeReceiver` (`shared.delivery.internal`, en los tests).

Si necesitas lo que responde el servicio, usa `deliverAndRead` con un record de respuesta (spec `shared/006`). Sigue las mismas reglas que `deliver`; además, un 2xx vacío, que no es JSON, que no encaja con el record o que pasa del tamaño máximo es un fallo definitivo: va a `failed_events` y devuelve `delivered() == false`, sin reintentar.

```java
record ContextResolution(String district, List<String> assets) {}

DeliveryReply<ContextResolution> reply = client.deliverAndRead("external-data", envelope, ContextResolution.class);
if (reply.delivered()) {
    // reply.body() trae la respuesta leída; los campos que falten llegan vacíos (null, o 0 y false en los primitivos): compruébalos
} else {
    // rechazada o ilegible, ya guardada en failed_events: deja el dato como no disponible (RF26)
}
```

