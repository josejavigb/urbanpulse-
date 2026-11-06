package com.urbanpulse.backend.urbancontext.importing;

import com.urbanpulse.backend.urbancontext.UrbanSource;
import org.springframework.stereotype.Component;
import org.springframework.boot.ssl.SslBundles;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;

@Component
public class MunicipalSourceClient implements UrbanSourceClient {
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private final SSLSocketFactory socketFactory;
    public MunicipalSourceClient(SslBundles bundles) {
        this.socketFactory = bundles.getBundle("municipal").createSslContext().getSocketFactory();
    }
    @Override
    public byte[] download(UrbanSource source) throws IOException {
        return download(URI.create(source.url()));
    }
    byte[] download(URI uri) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        if (connection instanceof HttpsURLConnection https) {
            https.setSSLSocketFactory(socketFactory);
        }
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "UrbanPulse/0.1 (UMA university project)");
        try {
            if (connection.getResponseCode() != 200) { throw new IOException("Respuesta municipal no disponible"); }
            try (var input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) { throw new IOException("Recurso demasiado grande"); }
                return bytes;
            }
        } finally { connection.disconnect(); }
    }
}
