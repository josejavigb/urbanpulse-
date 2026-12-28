package com.urbanpulse.externaldata.providers.municipal;

import com.urbanpulse.externaldata.ExternalSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Solo descarga acotada; el parser único pendiente validará el lote antes de publicarlo. */
public final class MunicipalDownloadClient {
    private static final String ROOT = "https://datosabiertos.malaga.eu/recursos/";
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private final RestClient rest;

    MunicipalDownloadClient(RestClient rest) { this.rest = Objects.requireNonNull(rest); }

    public static MunicipalDownloadClient secure(SslBundles bundles, Duration connectTimeout, Duration readTimeout) {
        if (connectTimeout == null || readTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()) throw new IllegalArgumentException("Invalid municipal timeout");
        var http = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER)
                .sslContext(bundles.getBundle("municipal").createSslContext()).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        return new MunicipalDownloadClient(RestClient.builder().requestFactory(factory).build());
    }

    public byte[] download(ExternalSource source) throws IOException {
        URI uri = sourceUri(source);
        try {
            return rest.get().uri(uri).header("User-Agent", "UrbanPulse (UMA university project)")
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() != 200) throw new IOException("Municipal resource unavailable");
                        byte[] bytes = response.getBody().readNBytes(MAX_BYTES + 1);
                        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("Invalid municipal resource size");
                        return bytes;
                    });
        } catch (RuntimeException e) {
            throw new IOException("Municipal download failed");
        }
    }

    static URI sourceUri(ExternalSource source) {
        if (source == null) throw new IllegalArgumentException("Municipal source required");
        return URI.create(ROOT + switch (source) {
            case NEIGHBOURHOODS -> "urbanismoEInfraestructura/planimetria/callejero/da_cartografiaBarrio-4326.geojson";
            case DISTRICTS -> "urbanismoEInfraestructura/planimetria/callejero/da_cartografiaDistritoMunicipal-4326.geojson";
            case BUS_STOPS -> "transporte/EMT/EMTLineasYParadas/lineasyparadas.geojson";
            case AEMET -> throw new IllegalArgumentException("Not a municipal source");
        });
    }
}
