package com.urbanpulse.backend.incidents.storage;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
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
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.api.BackoffStrategy;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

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

    @Override
    public StoredContent store(String storageKey, InputStream content) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Resource load(String storageKey) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<StoredContent> inspect(String storageKey) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Stream<String> keysOlderThan(Instant cutoff) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void delete(String storageKey) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void close() {
        writer.close();
        reader.close();
        http.close();
    }
}
