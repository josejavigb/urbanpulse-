package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.UnknownHostException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.core5.http.ConnectionRequestTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.api.BackoffStrategy;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * Guarda los adjuntos en un deposito privado compatible con S3 (ADR-0031, spec incidents/019): SeaweedFS en local y
 * Amazon S3 en el despliegue. Solo se registra si hay deposito configurado; una variable vacia cuenta como no
 * configurada. No llama al almacen al arrancar, asi que el backend arranca aunque este caido.
 */
@Component
@ConditionalOnExpression("!'${urbanpulse.storage.s3.bucket:}'.isBlank()")
class S3AttachmentStorage implements AttachmentStorage, AutoCloseable {

    /**
     * Plazos de las llamadas (ADR-0031 y ADR-0025). La escritura tiene un unico intento, limitado por writeTotal; las
     * demas, tres, limitados por readAttempt y readTotal.
     */
    record Timeouts(Duration connect, Duration writeTotal, Duration readAttempt, Duration readTotal) {

        static final Timeouts DEFAULT = new Timeouts(Duration.ofSeconds(2), Duration.ofSeconds(60),
                Duration.ofSeconds(5), Duration.ofSeconds(15));
    }

    private static final Logger log = LoggerFactory.getLogger(S3AttachmentStorage.class);

    /** Claves que genera la aplicacion (UUID). Cualquier otra se rechaza sin llamar al almacen y no se lista. */
    private static final Pattern KEY_SPACE = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    private final String bucket;
    private final AwsCredentialsProvider credentials;
    private final SdkHttpClient http;
    private final S3Client writer;
    private final S3Client reader;

    /** @throws IllegalStateException si solo se ha configurado una de las dos credenciales */
    @Autowired
    S3AttachmentStorage(@Value("${urbanpulse.storage.s3.bucket}") String bucket,
                        @Value("${urbanpulse.storage.s3.endpoint}") String endpoint,
                        @Value("${urbanpulse.storage.s3.region}") String region,
                        @Value("${urbanpulse.storage.s3.access-key}") String accessKey,
                        @Value("${urbanpulse.storage.s3.secret-key}") String secretKey) {
        this(bucket, endpoint, region, accessKey, secretKey, Timeouts.DEFAULT);
    }

    S3AttachmentStorage(String bucket, String endpoint, String region, String accessKey, String secretKey,
                        Timeouts timeouts) {
        this.bucket = bucket;
        this.credentials = credentialsFrom(accessKey, secretKey);
        this.http = Apache5HttpClient.builder()
                .connectionTimeout(timeouts.connect())
                .connectionAcquisitionTimeout(timeouts.connect())
                .socketTimeout(timeouts.writeTotal())
                .build();
        this.writer = client(endpoint, region, ClientOverrideConfiguration.builder()
                .apiCallTimeout(timeouts.writeTotal())
                .retryStrategy(AwsRetryStrategy.doNotRetry())
                .build());
        this.reader = client(endpoint, region, ClientOverrideConfiguration.builder()
                .apiCallAttemptTimeout(timeouts.readAttempt())
                .apiCallTimeout(timeouts.readTotal())
                .retryStrategy(AwsRetryStrategy.standardRetryStrategy().toBuilder()
                        .maxAttempts(3)
                        .backoffStrategy(BackoffStrategy.exponentialDelayHalfJitter(
                                Duration.ofMillis(500), Duration.ofSeconds(1)))
                        .circuitBreakerEnabled(false)
                        .build())
                .build());
    }

    private static AwsCredentialsProvider credentialsFrom(String accessKey, String secretKey) {
        if (accessKey.isBlank() != secretKey.isBlank()) {
            throw new IllegalStateException("URBANPULSE_STORAGE_S3_ACCESS_KEY y URBANPULSE_STORAGE_S3_SECRET_KEY van "
                    + "juntas: configura las dos o ninguna");
        }
        return accessKey.isBlank()
                ? DefaultCredentialsProvider.builder().build()
                : StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
    }

    private S3Client client(String endpoint, String region, ClientOverrideConfiguration overrides) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .httpClient(http)
                .overrideConfiguration(overrides)
                // Las sumas de comprobacion que el SDK anade por defecto no las entienden todos los almacenes S3; la
                // integridad se comprueba con el sha256 de los bytes leidos
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (!endpoint.isBlank()) {
            // Direccion propia: rutas /<deposito>/<clave>, sin el deposito en el nombre del servidor
            builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
        }
        return builder.build();
    }

    @Override
    public StorageLocation location() {
        return StorageLocation.OBJECT;
    }

    /**
     * Lee el contenido entero y lo escribe con creacion condicional y un unico intento. Un fallo es definitivo si la
     * peticion no ha salido o el almacen la ha rechazado; cualquier otro (409, 5xx, plazo agotado o conexion cortada)
     * es incierto: el objeto puede estar guardado.
     */
    @Override
    public StoredContent store(String storageKey, InputStream content) {
        requireInKeySpace(storageKey);
        byte[] bytes;
        try {
            bytes = content.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer el contenido del adjunto", e);
        }
        requireCredentials();
        try {
            writer.putObject(request -> request.bucket(bucket).key(storageKey).ifNoneMatch("*"),
                    RequestBody.fromBytes(bytes));
            return describe(bytes);
        } catch (SdkException e) {
            if (e instanceof S3Exception response && response.statusCode() == 412) {
                throw new AttachmentObjectAlreadyExistsException();
            }
            if (rejected(e) || neverSent(e)) {
                throw unavailable(e);
            }
            logFailure(e);
            throw new AttachmentStorageOutcomeUnknownException(e);
        }
    }

    /** Se piden antes de escribir: sin credenciales no se envia nada, y el SDK no distingue ese fallo de los demas. */
    private void requireCredentials() {
        try {
            credentials.resolveCredentials();
        } catch (SdkException e) {
            log.error("No hay credenciales para el almacen de adjuntos");
            throw new AttachmentStorageUnavailableException(e);
        }
    }

    /**
     * El almacen ha contestado que no hace la operacion: credenciales, deposito, demasiadas peticiones... El 409 no
     * cuenta, porque hay otra operacion en curso sobre la misma clave.
     */
    private static boolean rejected(SdkException failure) {
        return failure instanceof S3Exception response && response.statusCode() < 500 && response.statusCode() != 409;
    }

    /** No se ha podido conectar, o no habia una conexion libre: la peticion no ha salido. */
    private static boolean neverSent(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof NoRouteToHostException
                    || cause instanceof UnknownHostException || cause instanceof ConnectTimeoutException
                    || cause instanceof ConnectionRequestTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static AttachmentStorageUnavailableException unavailable(SdkException failure) {
        logFailure(failure);
        return new AttachmentStorageUnavailableException(failure);
    }

    /**
     * La respuesta al usuario no dice por que ha fallado el almacen, asi que queda en el log. Lleva el codigo o la clase
     * del fallo, nunca el mensaje, que puede traer la clave. Un rechazo suele ser un error de configuracion: va en ERROR.
     */
    private static void logFailure(SdkException failure) {
        if (failure instanceof S3Exception response) {
            log.atLevel(rejected(failure) ? Level.ERROR : Level.WARN)
                    .log("El almacen de adjuntos ha respondido con un error: {} (HTTP {})",
                            response.awsErrorDetails() == null ? null : response.awsErrorDetails().errorCode(),
                            response.statusCode());
            return;
        }
        Throwable root = failure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        log.warn("El almacen de adjuntos no ha completado la peticion: {}", root.getClass().getSimpleName());
    }

    /** Lee el objeto entero en memoria (20 MiB como mucho): un fallo salta aqui y el Resource se puede releer (D-42). */
    @Override
    public Resource load(String storageKey) {
        return new ByteArrayResource(read(storageKey)
                .orElseThrow(AttachmentContentMissingException::new));
    }

    /** El tamano y el sha256 salen de los bytes leidos, no del ETag ni de las sumas del proveedor. */
    @Override
    public Optional<StoredContent> inspect(String storageKey) {
        return read(storageKey).map(S3AttachmentStorage::describe);
    }

    /** Recorre todas las paginas antes de volver: un fallo a mitad salta aqui y no al consumir el stream. */
    @Override
    public Stream<String> keysOlderThan(Instant cutoff) {
        try {
            return reader.listObjectsV2Paginator(request -> request.bucket(bucket)).contents().stream()
                    .filter(object -> object.lastModified().isBefore(cutoff))
                    .map(S3Object::key)
                    .filter(key -> KEY_SPACE.matcher(key).matches())
                    .toList().stream();
        } catch (SdkException e) {
            throw unavailable(e);
        }
    }

    @Override
    public void delete(String storageKey) {
        requireInKeySpace(storageKey);
        try {
            reader.deleteObject(request -> request.bucket(bucket).key(storageKey));
        } catch (SdkException e) {
            throw unavailable(e);
        }
    }

    /** Vacio solo si falta el objeto: que falte el deposito es un fallo del almacen. */
    private Optional<byte[]> read(String storageKey) {
        requireInKeySpace(storageKey);
        try {
            return Optional.of(reader.getObjectAsBytes(request -> request.bucket(bucket).key(storageKey))
                    .asByteArrayUnsafe());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (SdkException e) {
            throw unavailable(e);
        }
    }

    private static void requireInKeySpace(String storageKey) {
        if (!KEY_SPACE.matcher(storageKey).matches()) {
            throw new IllegalArgumentException("Clave de almacenamiento fuera del espacio de claves");
        }
    }

    private static StoredContent describe(byte[] bytes) {
        try {
            return new StoredContent(bytes.length,
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la JVM", e);
        }
    }

    @Override
    public void close() {
        writer.close();
        reader.close();
        http.close();
    }
}
