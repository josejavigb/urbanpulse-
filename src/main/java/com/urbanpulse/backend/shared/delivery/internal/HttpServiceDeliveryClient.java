package com.urbanpulse.backend.shared.delivery.internal;

import com.urbanpulse.backend.shared.delivery.DeliveryReply;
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
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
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
 * <p>
 * {@link #deliverAndRead} sigue las mismas reglas y además lee la respuesta del 2xx (spec shared/006): como mucho
 * {@code max-response-bytes}, dentro del tiempo del intento. Si no se puede leer, es un fallo definitivo con su 2xx.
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
        Outcome outcome = call(destination, envelope, (request, timeout) -> {
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            return new Response(response.statusCode(), response.headers(), null);
        });
        if (outcome.delivered()) {
            log.info("Evento entregado eventId={} type={} destino={} codigo={} requestId={}", envelope.eventId(),
                    envelope.type(), destination, outcome.statusCode(), outcome.requestId());
        }
        return new DeliveryResult(outcome.delivered(), outcome.statusCode());
    }

    @Override
    public <T> DeliveryReply<T> deliverAndRead(String destination, EventEnvelope envelope, Class<T> responseType) {
        Outcome outcome = call(destination, envelope, this::sendReading);
        if (!outcome.delivered()) {
            return new DeliveryReply<>(false, outcome.statusCode(), null);
        }
        T body = read(outcome, responseType);
        if (body == null) {
            return unreadable(destination, envelope, outcome);
        }
        log.info("Evento entregado y respuesta leida eventId={} type={} destino={} codigo={} bytes={} requestId={}",
                envelope.eventId(), envelope.type(), destination, outcome.statusCode(), outcome.body().size(),
                outcome.requestId());
        return new DeliveryReply<>(true, outcome.statusCode(), body);
    }

    /** Envía con sus reintentos y su circuito, y clasifica la respuesta. Lo comparten deliver y deliverAndRead. */
    private Outcome call(String destination, EventEnvelope envelope, Sender sender) {
        DeliveryProperties.Destination target = destinationOf(destination);
        String body = json.writeValueAsString(envelope);
        Instant deadline = clock.instant().plus(properties.totalTimeout());
        CircuitBreaker circuit = circuitBreakers.circuitBreaker("delivery-" + destination, this::circuitConfig);
        // La configuración se guarda en el registro y se reutiliza en todas las llamadas al destino: no puede depender
        // de esta. El plazo de esta llamada viaja en cada TransientFailure
        Retry retry = retries.retry("delivery-" + destination, this::retryConfig);
        try {
            return retry.executeSupplier(() -> attempt(destination, target, envelope, body, circuit, deadline,
                    sender));
        } catch (TransientFailure e) {
            log.warn("Entrega fallida (transitoria) eventId={} type={} destino={} codigo={} requestId={}",
                    envelope.eventId(), envelope.type(), destination, e.statusCode, e.requestId);
            throw new DeliveryUnavailableException("El destino " + destination + " no responde ahora");
        }
    }

    private Outcome attempt(String destination, DeliveryProperties.Destination target, EventEnvelope envelope,
                            String body, CircuitBreaker circuit, Instant deadline, Sender sender) {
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
        Duration timeout = min(properties.readTimeout(), remaining);
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(target.url()))
                    .timeout(timeout)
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
        Response response;
        try {
            response = sender.send(request, timeout);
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
        int status = response.status();
        if (status >= 200 && status < 300) {
            circuit.onSuccess(elapsed, TimeUnit.NANOSECONDS);
            return new Outcome(true, status, requestId, response.body(),
                    response.headers().firstValue("Content-Type").orElse(null));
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
            throw new TransientFailure(status, retryAfter(response.headers()), requestId, deadline, true);
        }
        // Fallo definitivo: no cuenta para el circuito. Se guarda antes de dar la entrega por terminada
        circuit.releasePermission();
        failedEvents.record(destination, envelope, status);
        meters.counter("sli_failed_events", "destination", destination, "type", envelope.type()).increment();
        log.error("Evento rechazado de forma definitiva eventId={} type={} destino={} codigo={} requestId={}",
                envelope.eventId(), envelope.type(), destination, status, requestId);
        return new Outcome(false, status, requestId, null, null);
    }

    /**
     * Envía y lee el cuerpo de un 2xx, como mucho max-response-bytes, dentro del tiempo del intento: una respuesta que
     * deja de llegar cuenta como tiempo agotado, igual que si no llegaran las cabeceras. El de cualquier otro código no
     * se lee: se decide con el código, como en deliver.
     */
    private Response sendReading(HttpRequest request, Duration timeout) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<LimitedBody.Body>> future =
                http.sendAsync(request, info -> info.statusCode() >= 200 && info.statusCode() < 300
                        ? new LimitedBody(properties.maxResponseBytes()) : LimitedBody.skipped());
        try {
            HttpResponse<LimitedBody.Body> response = future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
            return new Response(response.statusCode(), response.headers(), response.body());
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("La respuesta no ha llegado entera a tiempo");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException failure) {
                throw failure;
            }
            if (e.getCause() instanceof IllegalArgumentException failure) {
                throw failure;
            }
            throw new IOException(e.getCause());
        }
    }

    /**
     * La respuesta leída como el tipo pedido, o null si no se puede: vacía, demasiado grande, sin Content-Type JSON,
     * mal formada o de otra forma (un array donde va un objeto, un texto donde va un número…). Los campos que el tipo
     * no tiene se ignoran, y los que faltan quedan vacíos: los valida quien la usa.
     */
    private <T> T read(Outcome outcome, Class<T> type) {
        LimitedBody.Body body = outcome.body();
        if (body == null || body.tooLarge() || body.size() == 0 || !isJson(outcome.contentType())) {
            return null;
        }
        try {
            return json.readerFor(type).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(body.bytes());
        } catch (JacksonException e) {
            return null;
        }
    }

    /** Un 2xx que no se puede leer: fallo definitivo, con su código, sin reintentar (spec shared/006, criterio 3). */
    private <T> DeliveryReply<T> unreadable(String destination, EventEnvelope envelope, Outcome outcome) {
        failedEvents.record(destination, envelope, outcome.statusCode());
        meters.counter("sli_failed_events", "destination", destination, "type", envelope.type()).increment();
        LimitedBody.Body body = outcome.body();
        log.error("Respuesta ilegible, se guarda como evento fallido eventId={} type={} destino={} codigo={} bytes={} "
                        + "contentType={} requestId={}", envelope.eventId(), envelope.type(), destination,
                outcome.statusCode(), body == null ? 0 : body.tooLarge() ? ">" + properties.maxResponseBytes()
                        : body.size(), outcome.contentType(), outcome.requestId());
        return new DeliveryReply<>(false, outcome.statusCode(), null);
    }

    /** application/json o un tipo application/...+json, con o sin parámetros (charset…). */
    static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        String mime = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return mime.equals("application/json") || mime.startsWith("application/") && mime.endsWith("+json");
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

    private static Duration retryAfter(HttpHeaders headers) {
        return headers.firstValue("Retry-After").flatMap(value -> {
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

    /** Cómo se envía la petición y qué se hace con el cuerpo: deliver lo descarta y deliverAndRead lo lee. */
    @FunctionalInterface
    private interface Sender {
        Response send(HttpRequest request, Duration timeout) throws IOException, InterruptedException;
    }

    /** La respuesta de un intento; body es null cuando no se lee. */
    private record Response(int status, HttpHeaders headers, LimitedBody.Body body) {
    }

    /** Un intento terminado: entregado (2xx) o rechazado de forma definitiva y ya guardado. */
    private record Outcome(boolean delivered, int statusCode, String requestId, LimitedBody.Body body,
                           String contentType) {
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
