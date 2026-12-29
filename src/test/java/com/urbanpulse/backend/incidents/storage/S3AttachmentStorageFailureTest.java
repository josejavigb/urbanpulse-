package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.urbanpulse.backend.incidents.storage.S3AttachmentStorage.Timeouts;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

/**
 * Fallos del almacen (spec incidents/019, criterios 3 y 14): cuales son definitivos y cuales inciertos, cuantas
 * peticiones se envian y que se escribe en el log. Un servidor HTTP local responde lo que pide cada caso.
 */
class S3AttachmentStorageFailureTest {

    private static final String KEY = "3f1c9a52-7d4e-4b8a-9c1e-0a2b3c4d5e6f";
    private static final String BUCKET = "deposito-privado";
    private static final String SECRET = "secreto-0123456789";
    /** Plazos cortos; la proporcion entre ellos es la de los reales. */
    private static final Timeouts SHORT = new Timeouts(Duration.ofMillis(500), Duration.ofSeconds(2),
            Duration.ofSeconds(1), Duration.ofSeconds(3));

    private final AtomicInteger requests = new AtomicInteger();
    private final CountDownLatch testFinished = new CountDownLatch(1);
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(S3AttachmentStorage.class);

    private HttpServer server;
    private volatile HttpHandler behaviour;
    private S3AttachmentStorage storage;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 200);
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            requests.incrementAndGet();
            behaviour.handle(exchange);
        });
        server.start();
        storage = storageAt("http://127.0.0.1:" + server.getAddress().getPort());
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void stopServer() {
        logger.detachAppender(logs);
        testFinished.countDown();
        storage.close();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    // --- Escritura ---

    @Test
    void store_connectionRefused_isUnavailable() {
        server.stop(0);

        assertDefinitive(storeFailure());
        assertLogsOneWarningWith("ConnectException");
    }

    /** 192.0.2.0/24 esta reservada para documentacion: nadie contesta. */
    @Test
    void store_connectionTimesOut_isUnavailable() {
        try (S3AttachmentStorage unreachable = storageAt("http://192.0.2.1:8333")) {
            assertDefinitive(storeFailure(unreachable));
        }
    }

    @Test
    void store_unknownHost_isUnavailable() {
        try (S3AttachmentStorage unknown = storageAt("http://no-existe.invalid:8333")) {
            assertDefinitive(storeFailure(unknown));
        }
    }

    @Test
    void store_withoutFreeConnection_isUnavailable() {
        // given: las 50 conexiones del cliente HTTP ocupadas por un almacen que no responde
        behaviour = this::neverRespond;
        // Con plazo de sobra: ninguna libera su conexion antes de la comprobacion, tampoco en una maquina lenta
        S3AttachmentStorage patient = storageAt("http://127.0.0.1:" + server.getAddress().getPort(),
                new Timeouts(Duration.ofSeconds(1), Duration.ofMinutes(1), Duration.ofSeconds(1), Duration.ofSeconds(3)));
        ExecutorService uploads = Executors.newFixedThreadPool(50);
        try {
            for (int i = 0; i < 50; i++) {
                uploads.submit(() -> storeFailure(patient));
            }
            await().atMost(Duration.ofSeconds(30)).until(() -> requests.get() == 50);

            // when / then: la siguiente no llega a enviarse
            assertDefinitive(storeFailure(patient));
            assertThat(requests).hasValue(50);
        } finally {
            uploads.shutdownNow();
            patient.close();
        }
    }

    /** Como en AWS con el rol de la instancia sin configurar: nada que firmar, nada enviado. */
    @Test
    void store_withoutAnyCredentials_isUnavailableWithoutSendingAnything() {
        List<String> isolated = List.of("aws.disableEc2Metadata", "aws.sharedCredentialsFile", "aws.configFile");
        isolated.forEach(property -> System.setProperty(property, property.contains("File") ? "no-existe" : "true"));
        try (S3AttachmentStorage withoutCredentials = new S3AttachmentStorage(BUCKET,
                "http://127.0.0.1:" + server.getAddress().getPort(), "us-east-1", "", "", SHORT)) {
            assertDefinitive(storeFailure(withoutCredentials));
            assertThat(requests).hasValue(0);
        } finally {
            isolated.forEach(System::clearProperty);
        }
    }

    @Test
    void store_412_isAlreadyExists() {
        behaviour = respond(412, "PreconditionFailed");

        assertThat(storeFailure()).isExactlyInstanceOf(AttachmentObjectAlreadyExistsException.class);
        assertThat(requests).hasValue(1);
    }

    @ParameterizedTest
    @CsvSource({"403,InvalidAccessKeyId", "404,NoSuchBucket", "429,SlowDown", "400,InvalidRequest"})
    void store_otherClientError_isUnavailableAndLogsWithoutSecrets(int status, String code) {
        behaviour = respond(status, code);

        assertDefinitive(storeFailure());

        assertThat(requests).hasValue(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).contains(code, String.valueOf(status));
        });
        assertNothingSecretLogged();
    }

    @ParameterizedTest
    @ValueSource(ints = {409, 500, 503})
    void store_conflictOrServerError_isOutcomeUnknown(int status) {
        behaviour = respond(status, "Whatever");

        assertThat(storeFailure()).isExactlyInstanceOf(AttachmentStorageOutcomeUnknownException.class);
        assertThat(requests).hasValue(1);
        assertLogsOneWarningWith(String.valueOf(status));
    }

    @Test
    void store_connectionCutAfterSending_isOutcomeUnknown() {
        behaviour = HttpExchange::close;

        assertThat(storeFailure()).isExactlyInstanceOf(AttachmentStorageOutcomeUnknownException.class);
        assertThat(requests).hasValue(1);
    }

    @Test
    void store_noResponse_isOutcomeUnknownWithinTheLimit() {
        behaviour = this::neverRespond;

        Instant start = Instant.now();
        Throwable failure = storeFailure();

        assertThat(failure).isExactlyInstanceOf(AttachmentStorageOutcomeUnknownException.class);
        assertThat(requests).hasValue(1);
        assertThat(Duration.between(start, Instant.now())).isLessThan(SHORT.writeTotal().plusSeconds(2));
        assertLogsOneWarningWith("Exception");
    }

    // --- Lectura, comprobacion, listado y borrado ---

    @Test
    void load_transientFailure_retriesAndReturnsContent() throws IOException {
        behaviour = exchange -> {
            if (requests.get() < 3) {
                respond(503, "ServiceUnavailable").handle(exchange);
            } else {
                exchange.sendResponseHeaders(200, 3);
                exchange.getResponseBody().write(new byte[] {1, 2, 3});
                exchange.close();
            }
        };

        assertThat(storage.load(KEY).getContentAsByteArray()).containsExactly(1, 2, 3);
        assertThat(requests).hasValue(3);
    }

    @Test
    void load_noResponse_isUnavailableWithinTheLimit() {
        behaviour = this::neverRespond;

        Instant start = Instant.now();
        Throwable failure = catchThrowable(() -> storage.load(KEY));

        assertThat(failure).isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
        assertThat(Duration.between(start, Instant.now())).isLessThan(SHORT.readTotal().plusSeconds(2));
        assertLogsOneWarningWith("Exception");
    }

    /** Que falte el deposito no demuestra que falte el objeto. */
    @Test
    void read_missingBucket_isUnavailableNotMissing() {
        behaviour = respond(404, "NoSuchBucket");

        assertThat(catchThrowable(() -> storage.load(KEY)))
                .isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
        assertThat(catchThrowable(() -> storage.inspect(KEY)))
                .isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
    }

    @Test
    void readListAndDelete_wrongCredentials_areUnavailableAndLogWithoutSecrets() {
        behaviour = respond(403, "SignatureDoesNotMatch");

        assertThat(catchThrowable(() -> storage.load(KEY)))
                .isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
        assertThat(catchThrowable(() -> storage.keysOlderThan(Instant.now())))
                .isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
        assertThat(catchThrowable(() -> storage.delete(KEY)))
                .isExactlyInstanceOf(AttachmentStorageUnavailableException.class);

        assertThat(logs.list).hasSize(3).allSatisfy(event ->
                assertThat(event.getFormattedMessage()).contains("SignatureDoesNotMatch"));
        assertNothingSecretLogged();
    }

    /** Un 500 INTERNAL_ERROR escribe la excepcion en el log: no puede llevar la clave fisica (criterio 14). */
    @Test
    void missingContentAndExistingObject_messagesDoNotCarryThePhysicalKey() {
        behaviour = respond(404, "NoSuchKey");
        assertThat(catchThrowable(() -> storage.load(KEY)))
                .isExactlyInstanceOf(AttachmentContentMissingException.class)
                .hasMessageNotContaining(KEY);

        behaviour = respond(412, "PreconditionFailed");
        assertThat(storeFailure()).hasMessageNotContaining(KEY);
    }

    private Throwable storeFailure() {
        return storeFailure(storage);
    }

    private static Throwable storeFailure(S3AttachmentStorage target) {
        return catchThrowable(() -> target.store(KEY, new ByteArrayInputStream(new byte[] {1, 2, 3})));
    }

    /** Exactamente esta clase: AttachmentStorageOutcomeUnknownException la extiende. */
    private static void assertDefinitive(Throwable failure) {
        assertThat(failure).isExactlyInstanceOf(AttachmentStorageUnavailableException.class);
    }

    /** Un 503 o un 202 no dejan mas rastro que este: sin el, no se sabria por que falla el almacen. */
    private void assertLogsOneWarningWith(String reason) {
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains(reason);
        });
        assertNothingSecretLogged();
    }

    private void assertNothingSecretLogged() {
        assertThat(logs.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(KEY, BUCKET, SECRET, "clave-de-acceso");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    private static S3AttachmentStorage storageAt(String endpoint) {
        return storageAt(endpoint, SHORT);
    }

    private static S3AttachmentStorage storageAt(String endpoint, Timeouts timeouts) {
        return new S3AttachmentStorage(BUCKET, endpoint, "us-east-1", "clave-de-acceso", SECRET, timeouts);
    }

    private void neverRespond(HttpExchange exchange) {
        try {
            testFinished.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** El mensaje del proveedor lleva el deposito y la clave, como hacen algunos: no deben llegar al log. */
    private static HttpHandler respond(int status, String code) {
        return exchange -> {
            byte[] body = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>" + code + "</Code><Message>"
                    + BUCKET + "/" + KEY + "</Message></Error>").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/xml");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        };
    }
}
