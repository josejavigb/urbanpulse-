package com.urbanpulse.backend.incidents.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.incidents.domain.StorageLocation;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

/** El adaptador real pasa el contrato del puerto contra un SeaweedFS de verdad (spec incidents/019, criterios 1, 2 y 4). */
class S3AttachmentStorageContractTest extends AttachmentStorageContractTest {

    private final SeaweedFsContainer seaweedFs = SeaweedFsContainer.shared();

    private String bucket;
    private TcpFaultProxy proxy;
    private S3AttachmentStorage storage;

    @BeforeEach
    void connectToNewBucket() {
        bucket = seaweedFs.newBucket();
        proxy = new TcpFaultProxy(seaweedFs.getHost(), seaweedFs.s3Port());
        storage = new S3AttachmentStorage(bucket, proxy.endpoint(), "us-east-1", SeaweedFsContainer.ACCESS_KEY,
                SeaweedFsContainer.SECRET_KEY);
    }

    @AfterEach
    void disconnect() {
        storage.close();
        proxy.close();
    }

    @Override
    protected AttachmentStorage storage() {
        return storage;
    }

    /** El almacen deja de aceptar conexiones. */
    @Override
    protected void makeStorageUnavailable() {
        proxy.close();
    }

    @Test
    void location_isObject() {
        assertThat(storage.location()).isEqualTo(StorageLocation.OBJECT);
    }

    @Test
    void store_twentyConcurrentWritesOfSameKey_onlyOneCreatesTheObject() throws Exception {
        // given: veinte contenidos distintos para la misma clave
        ExecutorService threads = Executors.newFixedThreadPool(20);
        try {
            List<Callable<StoredContent>> writes = IntStream.range(0, 20)
                    .<Callable<StoredContent>>mapToObj(i -> () -> {
                        try {
                            return storage.store(KEY, new ByteArrayInputStream(new byte[] {(byte) i, 1, 2}));
                        } catch (AttachmentObjectAlreadyExistsException e) {
                            return null;
                        }
                    }).toList();

            // when: cualquier otra excepcion hace fallar el test
            List<StoredContent> created = new ArrayList<>();
            for (Future<StoredContent> write : threads.invokeAll(writes)) {
                if (write.get() != null) {
                    created.add(write.get());
                }
            }

            // then
            assertThat(created).hasSize(1);
            assertThat(storage.inspect(KEY)).contains(created.get(0));
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void keysOlderThan_moreThanOnePage_returnsEveryKey() throws Exception {
        // given: la API S3 devuelve como mucho 1.000 objetos por pagina
        List<String> stored = IntStream.range(0, 1001).mapToObj(i -> "object-" + i).toList();
        ExecutorService threads = Executors.newFixedThreadPool(16);
        try (S3Client client = seaweedFs.client()) {
            List<Callable<Object>> writes = stored.stream().<Callable<Object>>map(key -> () -> client.putObject(
                    request -> request.bucket(bucket).key(key), RequestBody.fromBytes(new byte[] {1}))).toList();
            for (Future<Object> write : threads.invokeAll(writes)) {
                write.get();
            }
        } finally {
            threads.shutdownNow();
        }

        // when
        try (Stream<String> keys = storage.keysOlderThan(Instant.now().plus(Duration.ofHours(1)))) {
            // then
            assertThat(keys).containsExactlyInAnyOrderElementsOf(stored);
        }
    }

    /** La conciliacion solo puede ver, y borrar, objetos con el formato de clave de los adjuntos. */
    @Test
    void keysOlderThan_objectsOutsideKeySpace_areIgnored() {
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1}));
        try (S3Client client = seaweedFs.client()) {
            client.putObject(request -> request.bucket(bucket).key("otra/cosa.txt"),
                    RequestBody.fromBytes(new byte[] {1}));
        }

        try (Stream<String> keys = storage.keysOlderThan(Instant.now().plus(Duration.ofHours(1)))) {
            assertThat(keys).containsExactly(KEY);
        }
    }

    @Test
    void keysOlderThan_whenStorageFails_throwsAttachmentStorageUnavailableInsideTheCall() {
        makeStorageUnavailable();

        assertThatThrownBy(() -> storage.keysOlderThan(Instant.now()))
                .isInstanceOf(AttachmentStorageUnavailableException.class);
    }

    @Test
    void delete_whenStorageFails_throwsAttachmentStorageUnavailable() {
        storage.store(KEY, new ByteArrayInputStream(new byte[] {1}));
        makeStorageUnavailable();

        assertThatThrownBy(() -> storage.delete(KEY)).isInstanceOf(AttachmentStorageUnavailableException.class);
    }
}
