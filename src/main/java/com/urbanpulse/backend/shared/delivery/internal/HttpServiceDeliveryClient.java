package com.urbanpulse.backend.shared.delivery.internal;

import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.DeliveryUnavailableException;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import com.urbanpulse.backend.shared.delivery.ServiceDeliveryClient;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalBiFunction;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * El cliente del canal de entrega (ADR-0023, ADR-0025, spec shared/004, criterios 6 a 10). Cada llamada va por POST con
 * el sobre en JSON, la clave de servicio del destino en X-Service-Key y un X-Request-ID nuevo, y actúa según la
 * respuesta:
 * <ul>
 *   <li>2xx: entregado;</li>
 *   <li>401 o 403: clave mal configurada; suma sli_outbox_auth_errors_total y lanza, sin reintentar;</li>
 *   <li>error de red, tiempo agotado, 408, 429 o 5xx: transitorio; reintenta con espera creciente (o la de
 *   Retry-After) dentro del plazo total y, si no lo consigue, lanza;</li>
 *   <li>cualquier otro 4xx: definitivo; lo guarda en los eventos fallidos, suma sli_failed_events_total y termina
 *   bien;</li>
 *   <li>1xx o 3xx (una redirección, que el cliente no sigue) y una URL o una clave que no se pueden usar: configuración;
 *   lanza sin reintentar, nombrando la variable que hay que revisar.</li>
 * </ul>
 * Cada destino tiene su Circuit Breaker: cuentan como fallo los transitorios y los de clave, no los definitivos. El
 * log lleva el eventId, el type, el destino, el código y el requestId; nunca el incidentUuid, la clave ni el cuerpo.
 */
@Component
@EnableConfigurationProperties(DeliveryProperties.class)
class HttpServiceDeliveryClient implements ServiceDeliveryClient {

    private static final Logger log = LoggerFactory.getLogger(HttpServiceDeliveryClient.class);

    static final String SERVICE_KEY_HEADER = "X-Service-Key";
    static final String REQUEST_ID_HEADER = "X-Request-ID";

    private final DeliveryProperties properties;
    private final FailedEvents failedEvents;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final CircuitBreakerRegistry circuitBreakers;
    private final RetryRegistry retries;
    private final Clock clock;
    private final HttpClient http;

    HttpServiceDeliveryClient(DeliveryProperties properties, FailedEvents failedEvents, JsonMapper json,
                              MeterRegistry meters, CircuitBreakerRegistry circuitBreakers, RetryRegistry retries) {
        this.properties = properties;
        this.failedEvents = failedEvents;
        this.json = json;
        this.meters = meters;
        this.circuitBreakers = circuitBreakers;
        this.retries = retries;
        this.clock = Clock.systemUTC();
        this.http = HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build();
    }

    @Override
    public DeliveryResult deliver(String destination, EventEnvelope envelope) {
        DeliveryProperties.Destination target = destinationOf(destination);
        String body = json.writeValueAsString(envelope);
        Instant deadline = clock.instant().plus(properties.totalTimeout());
        CircuitBreaker circuit = circuitBreakers.circuitBreaker("delivery-" + destination, this::circuitConfig);
        // La configuración se guarda en el registro y se reutiliza en todas las llamadas al destino: no puede depender
        // de esta. El plazo de esta llamada viaja en cada TransientFailure
        Retry retry = retries.retry("delivery-" + destination, this::retryConfig);
        try {
            return retry.executeSupplier(() -> attempt(destination, target, envelope, body, circuit, deadline));
        } catch (TransientFailure e) {
            log.warn("Entrega fallida (transitoria) eventId={} type={} destino={} codigo={} requestId={}",
                    envelope.eventId(), envelope.type(), destination, e.statusCode, e.requestId);
            throw new DeliveryUnavailableException("El destino " + destination + " no responde ahora");
        }
    }

    private DeliveryResult attempt(String destination, DeliveryProperties.Destination target, EventEnvelope envelope,
                                   String body, CircuitBreaker circuit, Instant deadline) {
        Duration remaining = Duration.between(clock.instant(), deadline);
        if (remaining.isNegative() || remaining.isZero()) {
            throw new TransientFailure(0, null, null, deadline, false);
        }
        try {
            circuit.acquirePermission();
        } catch (CallNotPermittedException e) {
            log.warn("Circuito abierto, no se entrega eventId={} type={} destino={}", envelope.eventId(),
                    envelope.type(), destination);
            throw new DeliveryUnavailableException("El circuito del destino " + destination + " está abierto");
        }
        String requestId = UUID.randomUUID().toString();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(target.url()))
                    .timeout(min(properties.readTimeout(), remaining))
                    .header("Content-Type", "application/json")
                    .header(REQUEST_ID_HEADER, requestId)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        } catch (IllegalArgumentException e) {
            // URL mal escrita (sin esquema, con espacios…): es configuración, no un fallo del destino
            circuit.releasePermission();
            throw new DeliveryUnavailableException("La URL del destino " + destination + " no es válida: revisa "
                    + DeliveryProperties.urlVariable(destination));
        }
        try {
            request = HttpRequest.newBuilder(request, (name, value) -> true)
                    .header(SERVICE_KEY_HEADER, target.serviceKey())
                    .build();
        } catch (IllegalArgumentException e) {
            // Sin la causa ni el valor: el mensaje podría llevar la clave
            circuit.releasePermission();
            throw new DeliveryUnavailableException("La clave del destino " + destination + " no es válida: revisa "
                    + DeliveryProperties.keyVariable(destination));
        }
        long start = System.nanoTime();
        HttpResponse<Void> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.discarding());
        } catch (IllegalArgumentException e) {
            // Por ejemplo, un esquema que el cliente no admite (ftp://…)
            circuit.releasePermission();
            throw new DeliveryUnavailableException("La URL del destino " + destination + " no es válida: revisa "
                    + DeliveryProperties.urlVariable(destination));
        } catch (IOException e) {
            circuit.onError(System.nanoTime() - start, TimeUnit.NANOSECONDS, e);
            throw new TransientFailure(0, null, requestId, deadline, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            circuit.releasePermission();
            throw new DeliveryUnavailableException("Entrega interrumpida");
        }
        long elapsed = System.nanoTime() - start;
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            circuit.onSuccess(elapsed, TimeUnit.NANOSECONDS);
            log.info("Evento entregado eventId={} type={} destino={} codigo={} requestId={}", envelope.eventId(),
                    envelope.type(), destination, status, requestId);
            return new DeliveryResult(true, status);
        }
        if (status == 401 || status == 403) {
            circuit.onError(elapsed, TimeUnit.NANOSECONDS, new IllegalStateException("clave"));
            meters.counter("sli_outbox_auth_errors", "destination", destination).increment();
            log.error("Clave de servicio rechazada eventId={} type={} destino={} codigo={} requestId={}: revisa {}",
                    envelope.eventId(), envelope.type(), destination, status, requestId,
                    DeliveryProperties.keyVariable(destination));
            throw new DeliveryUnavailableException("El destino " + destination + " rechaza la clave de servicio");
        }
        if (status < 200 || (status >= 300 && status < 400)) {
            // Una redirección (o un 1xx) no es una respuesta del receptor: el cliente no las sigue, así que la URL
            // apunta a otro sitio. Es configuración: la publicación espera, nada va a failed_events
            circuit.onError(elapsed, TimeUnit.NANOSECONDS, new IllegalStateException("" + status));
            log.error("El destino {} responde {} (redirección) eventId={} requestId={}: revisa {}", destination,
                    status, envelope.eventId(), requestId, DeliveryProperties.urlVariable(destination));
            throw new DeliveryUnavailableException("El destino " + destination + " redirige la petición: revisa "
                    + DeliveryProperties.urlVariable(destination));
        }
        if (isTransient(status)) {
            circuit.onError(elapsed, TimeUnit.NANOSECONDS, new IllegalStateException("" + status));
            throw new TransientFailure(status, retryAfter(response), requestId, deadline, true);
        }
        // Fallo definitivo: no cuenta para el circuito. Se guarda antes de dar la entrega por terminada
        circuit.releasePermission();
        failedEvents.record(destination, envelope, status);
        meters.counter("sli_failed_events", "destination", destination, "type", envelope.type()).increment();
        log.error("Evento rechazado de forma definitiva eventId={} type={} destino={} codigo={} requestId={}",
                envelope.eventId(), envelope.type(), destination, status, requestId);
        return new DeliveryResult(false, status);
    }

    private DeliveryProperties.Destination destinationOf(String destination) {
        DeliveryProperties.Destination target = properties.destinations().get(destination);
        if (target == null || target.url() == null || target.url().isBlank()) {
            throw new DeliveryUnavailableException("Falta la variable de entorno "
                    + DeliveryProperties.urlVariable(destination));
        }
        if (target.serviceKey() == null || target.serviceKey().isBlank()) {
            throw new DeliveryUnavailableException("Falta la variable de entorno "
                    + DeliveryProperties.keyVariable(destination));
        }
        return target;
    }

    static boolean isTransient(int status) {
        return status == 408 || status == 429 || status >= 500;
    }

    private static Duration retryAfter(HttpResponse<?> response) {
        return response.headers().firstValue("Retry-After").flatMap(value -> {
            try {
                return Optional.of(Duration.ofSeconds(Long.parseLong(value.strip())));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    private CircuitBreakerConfig circuitConfig() {
        DeliveryProperties.CircuitBreaker c = properties.circuitBreaker();
        return CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(c.slidingWindowSize())
                .minimumNumberOfCalls(c.minimumNumberOfCalls())
                .failureRateThreshold(c.failureRateThreshold())
                .waitDurationInOpenState(c.waitInOpenState())
                .permittedNumberOfCallsInHalfOpenState(c.permittedCallsInHalfOpenState())
                .build();
    }

    private RetryConfig retryConfig() {
        DeliveryProperties.Retry r = properties.retry();
        IntervalFunction backoff = IntervalFunction.ofExponentialRandomBackoff(r.initialWait(), r.multiplier(),
                r.jitter());
        IntervalBiFunction<Object> interval = (attempt, either) -> {
            Duration wait = Duration.ofMillis(backoff.apply(attempt));
            if (!(either.isLeft() && either.getLeft() instanceof TransientFailure failure)) {
                return wait.toMillis();
            }
            if (failure.retryAfter != null) {
                wait = failure.retryAfter;
            }
            Duration remaining = Duration.between(clock.instant(), failure.deadline);
            return Math.max(0, min(wait, remaining).toMillis());
        };
        return RetryConfig.custom()
                .maxAttempts(r.maxAttempts())
                .intervalBiFunction(interval)
                .retryOnException(e -> e instanceof TransientFailure failure && failure.retryable
                        && clock.instant().isBefore(failure.deadline))
                .build();
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /** Un fallo transitorio de un intento: lo reintenta Retry, o acaba en DeliveryUnavailableException. */
    static final class TransientFailure extends RuntimeException {

        final int statusCode;
        final transient Duration retryAfter;
        final String requestId;
        final transient Instant deadline;
        final boolean retryable;

        TransientFailure(int statusCode, Duration retryAfter, String requestId, Instant deadline, boolean retryable) {
            super(null, null, false, false);
            this.statusCode = statusCode;
            this.retryAfter = retryAfter;
            this.requestId = requestId;
            this.deadline = deadline;
            this.retryable = retryable;
        }
    }
}
