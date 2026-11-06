package com.urbanpulse.backend.urbancontext.importing;

import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.HttpsConfigurator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.*;
import javax.net.ssl.*;
import java.net.*;
import java.security.KeyStore;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Certificado/clave ficticios de localhost, exclusivos de tests; contraseña pública sin uso operativo. */
@Tag("regression")
class MunicipalTlsRegressionTest {
    private final char[] password = "test-only-password".toCharArray();
    @Test
    void download_bundleTrust_acceptsLocalCertificateWithoutChangingGlobalTrust() throws Exception {
        var original = HttpsURLConnection.getDefaultSSLSocketFactory();
        var store = keyStore();
        var bundle = SslBundle.of(SslStoreBundle.of(store, new String(password), store));
        HttpsServer server = server(bundle.createSslContext());
        try {
            assertThat(client(bundle).download(uri(server, "localhost", "/data"))).isEqualTo(new byte[]{1, 2, 3});
            assertThat(HttpsURLConnection.getDefaultSSLSocketFactory()).isSameAs(original);
            assertThatThrownBy(() -> client(SslBundle.systemDefault()).download(uri(server, "localhost", "/data")))
                    .isInstanceOf(SSLHandshakeException.class);
            assertThatThrownBy(() -> client(bundle).download(uri(server, "127.0.0.1", "/data")))
                    .isInstanceOf(SSLHandshakeException.class);
            assertThatThrownBy(() -> client(bundle).download(uri(server, "localhost", "/redirect")))
                    .isInstanceOf(java.io.IOException.class).hasMessageContaining("no disponible");
            assertThatThrownBy(() -> client(bundle).download(uri(server, "localhost", "/large")))
                    .isInstanceOf(java.io.IOException.class).hasMessageContaining("demasiado grande");
        } finally { server.stop(0); }
    }
    private MunicipalSourceClient client(SslBundle bundle) {
        SslBundles bundles = mock(SslBundles.class);
        when(bundles.getBundle("municipal")).thenReturn(bundle);
        return new MunicipalSourceClient(bundles);
    }
    private KeyStore keyStore() throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = getClass().getResourceAsStream("/urbancontext/localhost-test.p12")) { store.load(input, password); }
        return store;
    }
    private HttpsServer server(SSLContext ssl) throws Exception {
        HttpsServer server = HttpsServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl));
        server.createContext("/data", exchange -> {
            exchange.sendResponseHeaders(200, 3);
            try (var out = exchange.getResponseBody()) { out.write(new byte[]{1, 2, 3}); }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/data");
            exchange.sendResponseHeaders(302, -1); exchange.close();
        });
        server.createContext("/large", exchange -> {
            byte[] body = new byte[16 * 1024 * 1024 + 1];
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start(); return server;
    }
    private URI uri(HttpsServer server, String host, String path) {
        return URI.create("https://" + host + ":" + server.getAddress().getPort() + path);
    }
}
