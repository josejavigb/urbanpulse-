package com.urbanpulse.externaldata.providers.aemet;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/** Transporte inactivo hasta su configuración explícita. No registra claves, cuerpos ni URLs temporales. */
public final class AemetClient {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AemetClient.class);
    private enum Phase { OPERATION, DATA, METADATA }
    private enum Reason { HTTP_STATUS, PROVIDER_STATUS, CONTENT_TYPE, RESPONSE_SIZE, TLS, CONNECT_TIMEOUT,
        READ_TIMEOUT, DNS, CONNECTION, IO, CLIENT, JSON, DESTINATION, BUDGET, CIRCUIT_OPEN }
    private static final String ROOT = "https://opendata.aemet.es";
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private final RestClient rest;
    private final BooleanSupplier reserveCall;
    private final Retry retry;
    private final CircuitBreaker circuit;

    public record Download(byte[] data, byte[] metadata, String metadataHash, Charset dataCharset) {
        public Download { data = data.clone(); metadata = metadata.clone(); }
        @Override public byte[] data() { return data.clone(); }
        @Override public byte[] metadata() { return metadata.clone(); }
    }
    private record Body(byte[] bytes, Charset charset) { }

    /** Status 0: validación, transporte o presupuesto. Los estados de proveedor se conservan para la política de refresco. */
    public static final class ProviderException extends RuntimeException {
        private final int status;
        private final String retryAfter;
        private final boolean transientFailure;
        private final Reason reason;
        private final Phase phase;
        private ProviderException(int status, String retryAfter) {
            this(status, retryAfter, status >= 500 && status <= 599, Reason.HTTP_STATUS, Phase.OPERATION);
        }
        private ProviderException(int status, String retryAfter, boolean transientFailure, Reason reason, Phase phase) {
            super("AEMET request failed (status " + status + ")");
            this.status = status;
            this.retryAfter = retryAfter;
            this.transientFailure = transientFailure;
            this.reason = reason;
            this.phase = phase;
        }
        private ProviderException at(Phase value) { return new ProviderException(status, retryAfter, transientFailure, reason, value); }
        public int status() { return status; }
        public String retryAfter() { return retryAfter; }
        public boolean transientFailure() { return transientFailure; }
    }

    AemetClient(RestClient rest, BooleanSupplier reserveCall) {
        this(rest, reserveCall, null, null);
    }

    private AemetClient(RestClient rest, BooleanSupplier reserveCall, Retry retry, CircuitBreaker circuit) {
        this.rest = Objects.requireNonNull(rest);
        this.reserveCall = Objects.requireNonNull(reserveCall);
        this.retry = retry;
        this.circuit = circuit;
    }

    /** Circuito compartido entre ciclos, configurado por el futuro arranque; nunca se crea un hilo propio. */
    public AemetClient withResilience(CircuitBreaker circuit, int maximumRetries, Duration wait) {
        Objects.requireNonNull(circuit);
        if (maximumRetries < 0 || maximumRetries > 1 || wait == null || wait.isNegative()
                || wait.compareTo(Duration.ofSeconds(5)) > 0) throw new IllegalArgumentException("Invalid AEMET retry policy");
        Retry retry = Retry.of("aemet", RetryConfig.custom().maxAttempts(maximumRetries + 1).waitDuration(wait)
                .retryOnException(error -> error instanceof ProviderException failure && failure.transientFailure()).build());
        return new AemetClient(rest, reserveCall, retry, circuit);
    }

    public static AemetClient secure(Duration connectTimeout, Duration readTimeout, BooleanSupplier reserveCall) {
        if (connectTimeout == null || readTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()) throw new IllegalArgumentException("Invalid AEMET timeout");
        var http = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return new AemetClient(RestClient.builder().requestFactory(factory).build(), reserveCall);
    }

    public Download fetch(String station, String apiKey) {
        try { return fetchInternal(station, apiKey); }
        catch (ProviderException e) {
            // Solo vocabulario controlado: no Throwable, causas, cabeceras, cuerpo o URI.
            int status = e.status >= 100 && e.status <= 599 ? e.status : 0;
            LOG.warn("AEMET failure phase={} reason={} status={}", e.phase, e.reason, status);
            throw e;
        }
        catch (IllegalArgumentException e) {
            LOG.warn("AEMET failure phase=CONFIGURATION reason=CONFIGURATION status=0");
            throw e;
        }
    }

    private Download fetchInternal(String station, String apiKey) {
        if (station == null || !station.matches("[A-Za-z0-9]{1,32}") || apiKey == null || apiKey.isBlank()
                || apiKey.chars().anyMatch(c -> c < 33 || c > 126)) throw new IllegalArgumentException("Invalid AEMET configuration");
        Body envelope = get(URI.create(ROOT + "/opendata/api/observacion/convencional/datos/estacion/" + station), apiKey, 65536, Phase.OPERATION);
        JsonNode node = tree(envelope, Phase.OPERATION);
        JsonNode status = node.get("estado");
        if (status == null || !status.isIntegralNumber() || status.intValue() != 200) {
            int code = status != null && status.isIntegralNumber() ? status.intValue() : 0;
            throw new ProviderException(code, null, code >= 500 && code <= 599, Reason.PROVIDER_STATUS, Phase.OPERATION);
        }
        // Validate both destinations before consuming download budget. Never cache or reuse expiring URLs.
        URI dataUri = destination(node.get("datos"), Phase.DATA);
        URI metadataUri = destination(node.get("metadatos"), Phase.METADATA);
        Body data = get(dataUri, null, 2 * 1024 * 1024, Phase.DATA);
        Body metadata = get(metadataUri, null, 256 * 1024, Phase.METADATA);
        if (!tree(data, Phase.DATA).isArray()) throw failure(Reason.JSON).at(Phase.DATA);
        if (!tree(metadata, Phase.METADATA).isObject()) throw failure(Reason.JSON).at(Phase.METADATA);
        return new Download(data.bytes(), metadata.bytes(), hash(metadata.bytes()), data.charset());
    }

    private Body get(URI uri, String key, int maximumBytes, Phase phase) {
        Supplier<Body> call = () -> getOnce(uri, key, maximumBytes, phase == Phase.DATA);
        if (retry != null) call = Retry.decorateSupplier(retry, call);
        if (circuit != null) call = CircuitBreaker.decorateSupplier(circuit, call);
        try { return call.get(); }
        catch (CallNotPermittedException e) { throw failure(Reason.CIRCUIT_OPEN).at(phase); }
        catch (ProviderException e) { throw e.at(phase); }
    }

    private Body getOnce(URI uri, String key, int maximumBytes, boolean dataPhase) {
        if (!reserveCall.getAsBoolean()) throw failure(Reason.BUDGET);
        try {
            var request = rest.get().uri(uri);
            if (key != null) request.header("api_key", key);
            return request.exchange((sent, response) -> {
                int status = response.getStatusCode().value();
                if (status != 200) throw new ProviderException(status, response.getHeaders().getFirst("Retry-After"));
                var type = response.getHeaders().getContentType();
                if (type == null) throw failure(Reason.CONTENT_TYPE);
                Charset charset = type.getCharset();
                boolean json = type.getType().equals("application")
                        && (type.getSubtype().equals("json") || type.getSubtype().endsWith("+json"));
                boolean observedPlain = dataPhase && type.getType().equals("text") && type.getSubtype().equals("plain")
                        && Charset.forName("ISO-8859-15").equals(charset);
                if (!(json && (charset == null || StandardCharsets.UTF_8.equals(charset))) && !observedPlain) {
                    throw failure(Reason.CONTENT_TYPE);
                }
                byte[] body = response.getBody().readNBytes(maximumBytes + 1);
                if (body.length == 0 || body.length > maximumBytes) throw failure(Reason.RESPONSE_SIZE);
                return new Body(body, charset == null ? StandardCharsets.UTF_8 : charset);
            });
        } catch (ProviderException e) {
            throw e;
        } catch (ResourceAccessException e) {
            // RestClient exceptions can include a URI or provider body. Do not retain that cause.
            Throwable cause = e;
            boolean tls = false;
            boolean connectTimeout = false, readTimeout = false, dns = false, connection = false;
            for (int i = 0; cause != null && i < 10; i++, cause = cause.getCause()) {
                tls |= cause instanceof javax.net.ssl.SSLException;
                connectTimeout |= cause instanceof java.net.http.HttpConnectTimeoutException;
                readTimeout |= cause instanceof java.net.http.HttpTimeoutException || cause instanceof java.net.SocketTimeoutException;
                dns |= cause instanceof java.net.UnknownHostException;
                connection |= cause instanceof java.net.ConnectException;
            }
            Reason reason = tls ? Reason.TLS : connectTimeout ? Reason.CONNECT_TIMEOUT : readTimeout ? Reason.READ_TIMEOUT
                    : dns ? Reason.DNS : connection ? Reason.CONNECTION : Reason.IO;
            throw new ProviderException(0, null, !tls, reason, Phase.OPERATION);
        } catch (RuntimeException e) {
            throw failure(Reason.CLIENT);
        }
    }

    private static ProviderException failure(Reason reason) { return new ProviderException(0, null, false, reason, Phase.OPERATION); }

    private static JsonNode tree(Body body, Phase phase) {
        try {
            String decoded = body.charset().newDecoder().decode(ByteBuffer.wrap(body.bytes())).toString();
            if (StandardCharsets.UTF_8.equals(body.charset()) && decoded.startsWith("\ufeff")) decoded = decoded.substring(1);
            JsonNode result = JSON.readTree(decoded);
            if (result == null || result.isNull()) throw failure(Reason.JSON).at(phase);
            return result;
        } catch (RuntimeException | java.nio.charset.CharacterCodingException e) { throw failure(Reason.JSON).at(phase); }
    }

    private static URI destination(JsonNode node, Phase phase) {
        try {
            if (node == null || !node.isString()) throw failure(Reason.DESTINATION).at(phase);
            URI uri = URI.create(node.asString());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !"opendata.aemet.es".equalsIgnoreCase(uri.getHost())
                    || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw failure(Reason.DESTINATION).at(phase);
            }
            return uri;
        } catch (RuntimeException e) { throw failure(Reason.DESTINATION).at(phase); }
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
