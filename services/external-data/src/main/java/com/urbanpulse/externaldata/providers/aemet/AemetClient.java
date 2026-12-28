package com.urbanpulse.externaldata.providers.aemet;

import java.net.URI;
import java.net.http.HttpClient;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/** Transporte inactivo hasta su configuración explícita. No registra claves, cuerpos ni URLs temporales. */
public final class AemetClient {
    private static final String ROOT = "https://opendata.aemet.es";
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private final RestClient rest;
    private final BooleanSupplier reserveCall;

    public record Download(byte[] data, byte[] metadata, String metadataHash) {
        public Download { data = data.clone(); metadata = metadata.clone(); }
        @Override public byte[] data() { return data.clone(); }
        @Override public byte[] metadata() { return metadata.clone(); }
    }

    /** Status 0: validación, transporte o presupuesto. Los estados de proveedor se conservan para la política de refresco. */
    public static final class ProviderException extends RuntimeException {
        private final int status;
        private final String retryAfter;
        private final boolean transientFailure;
        private ProviderException(int status, String retryAfter) {
            this(status, retryAfter, status >= 500 && status <= 599);
        }
        private ProviderException(int status, String retryAfter, boolean transientFailure) {
            super("AEMET request failed (status " + status + ")");
            this.status = status;
            this.retryAfter = retryAfter;
            this.transientFailure = transientFailure;
        }
        public int status() { return status; }
        public String retryAfter() { return retryAfter; }
        public boolean transientFailure() { return transientFailure; }
    }

    AemetClient(RestClient rest, BooleanSupplier reserveCall) {
        this.rest = Objects.requireNonNull(rest);
        this.reserveCall = Objects.requireNonNull(reserveCall);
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
        if (station == null || !station.matches("[A-Za-z0-9]{1,32}") || apiKey == null || apiKey.isBlank()
                || apiKey.chars().anyMatch(c -> c < 33 || c > 126)) throw new IllegalArgumentException("Invalid AEMET configuration");
        byte[] envelope = get(URI.create(ROOT + "/opendata/api/observacion/convencional/datos/estacion/" + station), apiKey, 65536);
        JsonNode node = tree(envelope);
        JsonNode status = node.get("estado");
        if (status == null || !status.isIntegralNumber() || status.intValue() != 200) {
            throw new ProviderException(status != null && status.isIntegralNumber() ? status.intValue() : 0, null);
        }
        // Validate both destinations before consuming download budget. Never cache or reuse expiring URLs.
        URI dataUri = destination(node.get("datos"));
        URI metadataUri = destination(node.get("metadatos"));
        byte[] data = get(dataUri, null, 2 * 1024 * 1024);
        byte[] metadata = get(metadataUri, null, 512 * 1024);
        if (!tree(data).isArray() || !tree(metadata).isObject()) throw new ProviderException(0, null);
        return new Download(data, metadata, hash(metadata));
    }

    private byte[] get(URI uri, String key, int maximumBytes) {
        if (!reserveCall.getAsBoolean()) throw new ProviderException(0, null);
        try {
            var request = rest.get().uri(uri);
            if (key != null) request.header("api_key", key);
            return request.exchange((sent, response) -> {
                int status = response.getStatusCode().value();
                if (status != 200) throw new ProviderException(status, response.getHeaders().getFirst("Retry-After"));
                var type = response.getHeaders().getContentType();
                if (type == null || !(type.getSubtype().equals("json") || type.getSubtype().endsWith("+json"))) {
                    throw new ProviderException(0, null);
                }
                byte[] body = response.getBody().readNBytes(maximumBytes + 1);
                if (body.length == 0 || body.length > maximumBytes) throw new ProviderException(0, null);
                return body;
            });
        } catch (ProviderException e) {
            throw e;
        } catch (ResourceAccessException e) {
            // RestClient exceptions can include a URI or provider body. Do not retain that cause.
            Throwable cause = e;
            boolean tls = false;
            for (int i = 0; cause != null && i < 10; i++, cause = cause.getCause()) {
                tls |= cause instanceof javax.net.ssl.SSLException;
            }
            throw new ProviderException(0, null, !tls);
        } catch (RuntimeException e) {
            throw new ProviderException(0, null);
        }
    }

    private static JsonNode tree(byte[] bytes) {
        try {
            JsonNode result = JSON.readTree(bytes);
            if (result == null || result.isNull()) throw new ProviderException(0, null);
            return result;
        } catch (RuntimeException e) { throw new ProviderException(0, null); }
    }

    private static URI destination(JsonNode node) {
        try {
            if (node == null || !node.isString()) throw new ProviderException(0, null);
            URI uri = URI.create(node.asString());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !"opendata.aemet.es".equalsIgnoreCase(uri.getHost())
                    || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw new ProviderException(0, null);
            }
            return uri;
        } catch (RuntimeException e) { throw new ProviderException(0, null); }
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
