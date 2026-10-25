# Ejemplos de referencia (backend)

Esqueletos para copiar la **forma**, no el contenido. Las rutas de fichero usan la estructura de módulos de ADR-0003. Lo que depende de una ADR en propuesta está marcado. Se omiten los imports: Spring Boot 4 movió algunos paquetes, así que deja que el IDE los resuelva. Ante una duda de versión, consulta la [guía de migración a Boot 4](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide).

## 1. Acción de dominio con `:accion` (ADR-0008)

```java
// lifecycle/web/IncidentLifecycleController.java
@RestController
@RequestMapping("/api/v1/incidents")
class IncidentLifecycleController {

    private final LifecycleService lifecycle;

    IncidentLifecycleController(LifecycleService lifecycle) {
        this.lifecycle = lifecycle;
    }

    @PostMapping("/{id}:validate")
    @PreAuthorize("hasRole('OPERATOR')")   // [si ADR-0007]; con ADR-0001, control de rol con el JWT manual
    StatusChangeResponse validate(@PathVariable Long id, @Valid @RequestBody ValidateIncidentRequest body) {
        return lifecycle.validate(id, body.reason());
    }
}

record ValidateIncidentRequest(@NotBlank @Size(max = 500) String reason) {}
```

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

```java
// shared/error/DomainException.java
public abstract class DomainException extends RuntimeException {
    private final String code;
    private final HttpStatus status;
    protected DomainException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }
    public String code() { return code; }
    public HttpStatus status() { return status; }
}

// shared/error/ApiExceptionHandler.java
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(DomainException.class)
    ProblemDetail handleDomain(DomainException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        pd.setProperty("code", ex.code());
        pd.setProperty("requestId", MDC.get("requestId"));
        return pd;
    }

    // Validación de @Valid → 422 (por defecto Spring devuelve 400)
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(422), "Invalid input data");
        pd.setProperty("code", "VALIDATION_ERROR");
        pd.setProperty("requestId", MDC.get("requestId"));
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
            .map(e -> Map.of("field", e.getField(), "message", String.valueOf(e.getDefaultMessage())))
            .toList());
        return ResponseEntity.status(422).body(pd);
    }
}
```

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
