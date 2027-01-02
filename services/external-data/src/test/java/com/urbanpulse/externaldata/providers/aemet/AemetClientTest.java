package com.urbanpulse.externaldata.providers.aemet;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.time.Duration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AemetClientTest {
    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_connectTimeoutKeepsCategoryWhenWrappingConnectionError(org.springframework.boot.test.system.CapturedOutput output) {
        var timeout = new java.net.http.HttpConnectTimeoutException("private-test-key");
        timeout.initCause(new java.net.ConnectException("https://private.example/?api_key=private-test-key"));
        server.expect(requestTo(OPERATION)).andRespond(withException(timeout));
        assertThat(catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class).transientFailure()).isTrue();
        assertThat(output.getOut()).contains("phase=OPERATION reason=CONNECT_TIMEOUT status=0")
                .doesNotContain("private-test-key", "private.example");
        server.verify();
    }
    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_timeoutLogsBoundedPhaseWithoutSecretOrCause(org.springframework.boot.test.system.CapturedOutput output) {
        server.expect(requestTo(OPERATION)).andRespond(withException(new java.net.SocketTimeoutException("private-test-key ?signature=private")));
        var failure = catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class);
        assertThat(failure.getCause()).isNull();
        assertThat(output.getOut()).contains("phase=OPERATION reason=READ_TIMEOUT status=0")
                .doesNotContain("private-test-key", "signature=private", OPERATION);
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_metadataMimeFailureLogsPhaseWithoutTemporaryUrl(org.springframework.boot.test.system.CapturedOutput output) {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data").replace(ROOT + "/metadata", ROOT + "/metadata?signature=private"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/metadata?signature=private")).andRespond(withSuccess("private-body", MediaType.TEXT_HTML));
        assertThatThrownBy(() -> client().fetch("6175X", "private-test-key")).isInstanceOf(AemetClient.ProviderException.class);
        assertThat(output.getOut()).contains("phase=METADATA reason=CONTENT_TYPE status=0")
                .doesNotContain("private-test-key", "signature=private", "private-body");
        server.verify();
    }
    @Test
    @org.junit.jupiter.api.Tag("regression")
    void fetch_observedLatin9PlainData_preservesRawBytesAndDecodesNonAscii() {
        byte[] raw = "[{\"ubi\":\"Rincón €\"}]".getBytes(java.nio.charset.Charset.forName("ISO-8859-15"));
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andExpect(headerDoesNotExist("api_key"))
                .andRespond(withSuccess(raw, MediaType.parseMediaType("text/plain;charset=ISO-8859-15")));
        server.expect(requestTo(ROOT + "/metadata")).andRespond(withSuccess("{\"unidad\":\"precipitación\"}", MediaType.APPLICATION_JSON));
        var result = client().fetch("6175X", "private-test-key");
        assertThat(result.data()).containsExactly(raw);
        assertThat(result.dataCharset()).isEqualTo(java.nio.charset.Charset.forName("ISO-8859-15"));
        assertThat(new String(result.data(), result.dataCharset())).contains("Rincón €");
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void fetch_otherPlainTypesOrWrongPhase_remainRejected() {
        for (String type : new String[]{"text/plain", "text/plain;charset=UTF-8", "text/html;charset=ISO-8859-15", "application/octet-stream"}) {
            server.reset();
            server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
            server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.parseMediaType(type)));
            assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
            server.verify();
        }
        server.reset();
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.parseMediaType("text/plain;charset=ISO-8859-15")));
        assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void fetch_plainMetadataAndMalformedUtf8OrNonJsonData_remainRejectedWithoutRetry() {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/metadata")).andRespond(withSuccess("{}", MediaType.parseMediaType("text/plain;charset=ISO-8859-15")));
        assertThatThrownBy(() -> client().fetch("6175X", "private-test-key")).isInstanceOf(AemetClient.ProviderException.class)
                .hasMessageNotContaining("private-test-key");
        server.verify();
        for (byte[] bytes : new byte[][]{new byte[]{91,34,(byte)0xc3,40,34,93}, "<html>bad</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8)}) {
            server.reset();
            server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
            server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess(bytes, MediaType.APPLICATION_JSON));
            server.expect(requestTo(ROOT + "/metadata")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
            var failure = catchThrowableOfType(() -> client().fetch("6175X", "key"), AemetClient.ProviderException.class);
            assertThat(failure.transientFailure()).isFalse();
            assertThat(failure.getCause()).isNull();
            server.verify();
        }
    }
    private static final String ROOT = "https://opendata.aemet.es";
    private static final String OPERATION = ROOT + "/opendata/api/observacion/convencional/datos/estacion/6175X";
    private MockRestServiceServer server;
    private RestClient rest;
    private final AtomicInteger reserved = new AtomicInteger();

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        rest = builder.build();
    }
    private AemetClient client() { return new AemetClient(rest, () -> { reserved.incrementAndGet(); return true; }); }
    private static String envelope(String data) {
        return "{\"estado\":200,\"datos\":\"" + data + "\",\"metadatos\":\"" + ROOT + "/metadata\"}";
    }

    @Test
    void fetch_twoSteps_authenticatesOnlyOperationAndReservesEveryRequest() {
        server.expect(requestTo(OPERATION)).andExpect(header("api_key", "private-test-key"))
                .andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andExpect(headerDoesNotExist("api_key"))
                .andRespond(withSuccess("[{\"idema\":\"6175X\"}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/metadata")).andExpect(headerDoesNotExist("api_key"))
                .andRespond(withSuccess("{\"campos\":[]}", MediaType.APPLICATION_JSON));
        var result = client().fetch("6175X", "private-test-key");
        assertThat(new String(result.data(), java.nio.charset.StandardCharsets.UTF_8)).contains("6175X");
        assertThat(result.metadataHash()).hasSize(64);
        assertThat(reserved.get()).isEqualTo(3);
        server.verify();
    }

    @Test
    void fetch_untrustedDownloadLocations_rejectsBeforeDownload() {
        for (String location : new String[]{"http://opendata.aemet.es/data", "https://evil.example/data",
                "https://user@opendata.aemet.es/data", "https://opendata.aemet.es:444/data",
                "https://opendata.aemet.es/data#fragment"}) {
            server.reset();
            server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(location), MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> client().fetch("6175X", "private-test-key"))
                    .isInstanceOf(AemetClient.ProviderException.class).hasMessageNotContaining(location);
            server.verify();
        }
    }

    @Test
    void fetch_httpOrEnvelopeFailure_preservesStatusWithoutSecretBody() {
        server.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "3600").body("private-test-key"));
        var failure = catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class);
        assertThat(failure.status()).isEqualTo(429);
        assertThat(failure.retryAfter()).isEqualTo("3600");
        assertThat(failure.transientFailure()).isFalse();
        assertThat(failure).hasMessageNotContaining("private-test-key");
        server.verify();
        server.reset();
        server.expect(requestTo(OPERATION)).andRespond(withSuccess("{\"estado\":404}", MediaType.APPLICATION_JSON));
        assertThat(catchThrowableOfType(() -> client().fetch("6175X", "key"), AemetClient.ProviderException.class).status()).isEqualTo(404);
        server.verify();
    }

    @Test
    void fetch_exhaustedBudget_doesNotMakeRequest() {
        assertThatThrownBy(() -> new AemetClient(rest, () -> false).fetch("6175X", "key"))
                .isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
    }

    @Test
    void fetch_invalidStationOrKey_doesNotMakeRequest() {
        assertThatThrownBy(() -> client().fetch("../other", "key")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client().fetch("6175X", "\r\nsecret")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client().fetch("6175X", " ")).isInstanceOf(IllegalArgumentException.class);
        server.verify();
    }

    @Test
    void fetch_redirectOrInvalidContent_failsClosed() {
        server.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.FOUND).header("Location", "https://evil.example"));
        assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
        server.reset();
        server.expect(requestTo(OPERATION)).andRespond(withSuccess("{}", MediaType.TEXT_HTML));
        assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
    }

    @Test
    void fetch_oversizeEnvelope_failsBeforeParsing() {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(" ".repeat(65537), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void fetch_metadataAboveSpecLimit_rejectsAt256KiB() {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/metadata")).andRespond(withSuccess("{\"padding\":\"" + "x".repeat(256 * 1024) + "\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client().fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        server.verify();
    }

    @Test
    void secureClient_nonPositiveTimeout_rejects() {
        assertThatThrownBy(() -> AemetClient.secure(Duration.ZERO, Duration.ofSeconds(5), () -> true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_expiredDownload_discardsPartialResultAndNeverForwardsKey(org.springframework.boot.test.system.CapturedOutput output) {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/expired"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/expired")).andExpect(headerDoesNotExist("api_key"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));
        var failure = catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class);
        assertThat(failure.status()).isEqualTo(403);
        assertThat(failure.transientFailure()).isFalse();
        assertThat(output.getOut()).contains("phase=DATA reason=HTTP_STATUS status=403").doesNotContain("private-test-key");
        server.verify();
    }

    @Test
    void fetch_budgetExhaustedAfterData_doesNotDownloadMetadata() {
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        var client = new AemetClient(rest, () -> reserved.incrementAndGet() <= 2);
        assertThat(catchThrowableOfType(() -> client.fetch("6175X", "key"), AemetClient.ProviderException.class).transientFailure()).isFalse();
        server.verify();
    }

    @Test
    void fetch_transportFailure_isSanitizedAndTransient() {
        server.expect(requestTo(OPERATION)).andRespond(withException(new java.net.SocketTimeoutException("private-test-key")));
        var failure = catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class);
        assertThat(failure.transientFailure()).isTrue();
        assertThat(failure.getCause()).isNull();
        assertThat(failure).hasMessageNotContaining("private-test-key");
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_tlsFailure_isSanitizedAndNotRetried(org.springframework.boot.test.system.CapturedOutput output) {
        server.expect(requestTo(OPERATION)).andRespond(withException(new javax.net.ssl.SSLHandshakeException("private-test-key")));
        var failure = catchThrowableOfType(() -> client().fetch("6175X", "private-test-key"), AemetClient.ProviderException.class);
        assertThat(failure.transientFailure()).isFalse();
        assertThat(failure.getCause()).isNull();
        assertThat(output.getOut()).contains("phase=OPERATION reason=TLS status=0").doesNotContain("private-test-key");
        server.verify();
    }

    @Test
    void fetch_transientFailure_retriesOnceAndReservesEachAttempt() {
        server.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(OPERATION)).andRespond(withSuccess(envelope(ROOT + "/data"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/data")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ROOT + "/metadata")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client().withResilience(CircuitBreaker.ofDefaults("aemet"), 1, Duration.ZERO).fetch("6175X", "key");
        assertThat(reserved.get()).isEqualTo(4);
        server.verify();
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void fetch_persistentFailure_stopsAfterOneRetry(org.springframework.boot.test.system.CapturedOutput output) {
        server.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(OPERATION)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client().withResilience(CircuitBreaker.ofDefaults("aemet"), 1, Duration.ZERO)
                .fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
        assertThat(reserved.get()).isEqualTo(2);
        assertThat(output.getOut()).containsOnlyOnce("AEMET failure phase=OPERATION reason=HTTP_STATUS status=503");
        server.verify();
    }

    @Test
    void fetch_openCircuit_doesNotSpendBudgetOrReachHttp() {
        var circuit = CircuitBreaker.ofDefaults("aemet");
        circuit.transitionToOpenState();
        assertThatThrownBy(() -> client().withResilience(circuit, 1, Duration.ZERO).fetch("6175X", "key"))
                .isInstanceOf(AemetClient.ProviderException.class);
        assertThat(reserved.get()).isZero();
        server.verify();
    }

    @Test
    void fetch_nonTransientFailure_isNotRetriedByResiliencePolicy() {
        for (var status : new HttpStatus[]{HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN, HttpStatus.TOO_MANY_REQUESTS}) {
            server.reset();
            server.expect(requestTo(OPERATION)).andRespond(withStatus(status));
            assertThatThrownBy(() -> client().withResilience(CircuitBreaker.ofDefaults("aemet"), 1, Duration.ZERO)
                    .fetch("6175X", "key")).isInstanceOf(AemetClient.ProviderException.class);
            server.verify();
        }
        assertThat(reserved.get()).isEqualTo(3);
    }
}
