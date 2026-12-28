package com.urbanpulse.backend.incidents.storage;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * SeaweedFS real para los tests (ADR-0031), con la misma version que docker-compose.yml. Los tests que no lo paran
 * comparten shared(): cada uno usa un deposito nuevo.
 */
public final class SeaweedFsContainer extends GenericContainer<SeaweedFsContainer> {

    public static final String ACCESS_KEY = "test-access";
    public static final String SECRET_KEY = "test-secret-0123456789";
    private static final int S3_PORT = 8333;

    private static SeaweedFsContainer shared;

    public SeaweedFsContainer() {
        super("chrislusf/seaweedfs:4.59");
        withCommand("server", "-s3", "-dir=/data");
        withEnv("AWS_ACCESS_KEY_ID", ACCESS_KEY);
        withEnv("AWS_SECRET_ACCESS_KEY", SECRET_KEY);
        withExposedPorts(S3_PORT);
        // Sin credenciales responde 403: la API S3 ya atiende
        waitingFor(Wait.forHttp("/").forPort(S3_PORT).forStatusCodeMatching(status -> status < 500)
                .withStartupTimeout(Duration.ofMinutes(2)));
    }

    /** Uno por JVM; Testcontainers lo retira al terminar. */
    public static synchronized SeaweedFsContainer shared() {
        if (shared == null) {
            SeaweedFsContainer container = new SeaweedFsContainer();
            container.start();
            shared = container;
        }
        return shared;
    }

    /** Usa siempre el mismo puerto de la maquina, para que siga siendo el mismo tras parar y arrancar el contenedor. */
    public SeaweedFsContainer onHostPort(int hostPort) {
        addFixedExposedPort(hostPort, S3_PORT);
        return this;
    }

    public int s3Port() {
        return getMappedPort(S3_PORT);
    }

    public String endpoint() {
        return "http://" + getHost() + ":" + s3Port();
    }

    /** Cliente de los tests, para preparar y mirar el almacen sin pasar por el adaptador. */
    public S3Client client() {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint()))
                .forcePathStyle(true)
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .build();
    }

    public String newBucket() {
        String bucket = "test-" + UUID.randomUUID();
        try (S3Client client = client()) {
            client.createBucket(request -> request.bucket(bucket));
        }
        return bucket;
    }
}
