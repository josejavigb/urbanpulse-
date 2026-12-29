package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.SeaweedFsContainer;
import com.urbanpulse.backend.incidents.storage.TcpFaultProxy;
import com.urbanpulse.backend.incidents.storage.TcpFaultProxy.Mode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * El almacen externo parado, sin responder o que corta la conexion (Q7, spec incidents/019, criterios 8, 9 y 10), con
 * fallos de red de verdad delante de un SeaweedFS real. El contexto arranca con el almacen parado.
 */
@SpringBootTest(properties = {"urbanpulse.storage.active-location=OBJECT",
        "urbanpulse.storage.path=target/test-attachments-019-outage",
        "spring.datasource.hikari.maximum-pool-size=" + S3StorageOutageIntegrationTest.POOL_SIZE})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class S3StorageOutageIntegrationTest {

    static final int POOL_SIZE = 2;

    private static final AtomicLong NEXT_USER = new AtomicLong(19500);

    private static TcpFaultProxy proxy;
    private static String bucket;

    @DynamicPropertySource
    static void stoppedStorage(DynamicPropertyRegistry registry) {
        SeaweedFsContainer seaweedFs = SeaweedFsContainer.shared();
        bucket = seaweedFs.newBucket();
        proxy = new TcpFaultProxy(seaweedFs.getHost(), seaweedFs.s3Port());
        proxy.mode(Mode.REFUSE);
        registry.add("urbanpulse.storage.s3.bucket", () -> bucket);
        registry.add("urbanpulse.storage.s3.endpoint", proxy::endpoint);
        registry.add("urbanpulse.storage.s3.access-key", () -> SeaweedFsContainer.ACCESS_KEY);
        registry.add("urbanpulse.storage.s3.secret-key", () -> SeaweedFsContainer.SECRET_KEY);
    }

    @AfterAll
    static void closeProxy() {
        proxy.close();
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttachmentReconciliationTask reconciliation;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private AttachmentStorageSelector storages;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    private Map<String, Instant> objectsBefore;

    @BeforeEach
    void newCitizenAndCountObjects() {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.getAndIncrement());
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        objectsBefore = objects();
    }

    // --- Parado (criterio 8) ---

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void storageStopped_incidentIs201_uploadIs503_andRetryStoresOnce(boolean withKey) throws Exception {
        // given: una incidencia con un adjunto de antes
        network(Mode.FORWARD);
        long earlierIncident = createIncident();
        long earlierId = idOf(upload(earlierIncident, null));
        Map<String, Object> earlierRow = jdbc.queryForMap("select * from attachments where id = ?", earlierId);
        UUID key = withKey ? UUID.randomUUID() : null;

        // when: el almacen se para
        network(Mode.REFUSE);
        long incidentId = createIncident();
        assertUnavailable(upload(incidentId, key));

        // then: ni la incidencia ni el adjunto anterior cambian, y no queda nada visible de la subida
        assertThat(availableIn(incidentId)).isZero();
        assertThat(jdbc.queryForMap("select * from attachments where id = ?", earlierId)).isEqualTo(earlierRow);
        assertThat(jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId))
                .isEqualTo("REPORTED");
        assertUnavailable(download(earlierId));

        // y cuando vuelve, repetir la subida deja una fila y un objeto
        network(Mode.FORWARD);
        assertThat(upload(incidentId, key).getStatus()).isEqualTo(201);
        assertThat(rowsIn(incidentId)).isEqualTo(1);
        assertThat(availableIn(incidentId)).isEqualTo(1);
        assertThat(newObjects()).hasSize(2); // el de antes y este
        assertThat(download(earlierId).getStatus()).isEqualTo(200);
    }

    // --- Acepta y no responde (criterio 9) ---

    @Test
    void storageHangs_moreRequestsThanPoolConnections_newIncidentIs201WithoutWaiting() throws Exception {
        // given: tres veces mas peticiones que conexiones, esperando todas al almacen
        network(Mode.FORWARD);
        long incidentId = createIncident();
        long storedId = idOf(upload(incidentId, null));
        network(Mode.HANG);
        int acceptedBefore = proxy.acceptedConnections();
        ExecutorService clients = Executors.newCachedThreadPool();
        try {
            List<Future<MockHttpServletResponse>> keyed = new ArrayList<>();
            List<Future<MockHttpServletResponse>> keyless = new ArrayList<>();
            List<Future<MockHttpServletResponse>> downloads = new ArrayList<>();
            for (int i = 0; i < POOL_SIZE; i++) {
                UUID key = UUID.randomUUID();
                keyed.add(clients.submit(() -> upload(incidentId, key)));
                keyless.add(clients.submit(() -> upload(incidentId, null)));
                downloads.add(clients.submit(() -> download(storedId)));
            }
            await().atMost(Duration.ofSeconds(4))
                    .until(() -> proxy.acceptedConnections() - acceptedBefore >= 3 * POOL_SIZE);

            // when
            Instant start = Instant.now();
            createIncident();

            // then: el alta no espera al almacen, y las demas siguen esperando
            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
            assertThat(keyed).noneMatch(Future::isDone);
            assertThat(keyless).noneMatch(Future::isDone);
            assertThat(downloads).noneMatch(Future::isDone);

            // y al cortar y volver el almacen, cada una acaba con su respuesta
            proxy.mode(Mode.FORWARD);
            for (Future<MockHttpServletResponse> response : keyed) {
                assertThat(response.get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(202);
            }
            for (Future<MockHttpServletResponse> response : keyless) {
                assertUnavailable(response.get(20, TimeUnit.SECONDS));
            }
            for (Future<MockHttpServletResponse> response : downloads) {
                assertThat(response.get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(200);
            }
        } finally {
            clients.shutdownNow();
        }
    }

    // --- Corta despues de guardar (criterio 10) ---

    @Test
    void responseLostAfterStoring_withKey_returns202AndReconciliationPublishes() throws Exception {
        // given
        network(Mode.FORWARD);
        long incidentId = createIncident();
        UUID key = UUID.randomUUID();
        network(Mode.CUT_RESPONSE);

        // when
        MockHttpServletResponse response = upload(incidentId, key);

        // then: 202, con el objeto ya guardado y la reserva pendiente
        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(availableIn(incidentId)).isZero();
        Map<String, Instant> stored = newObjects();
        assertThat(stored).hasSize(1);

        // y la conciliacion la publica con el objeto que ya habia, sin volver a escribirlo
        network(Mode.FORWARD);
        jdbc.update("update attachments set attempted_at = attempted_at - interval '20 minutes' where incident_id = ?",
                incidentId);
        reconciliation.reconcile();
        assertThat(rowsIn(incidentId)).isEqualTo(1);
        assertThat(availableIn(incidentId)).isEqualTo(1);
        assertThat(newObjects()).isEqualTo(stored);
        assertThat(stored).containsOnlyKeys(storageKeyIn(incidentId));
    }

    @Test
    void responseLostAfterStoring_withoutKey_returns503AndOrphanIsSweptAfterGrace() throws Exception {
        // given
        network(Mode.FORWARD);
        long incidentId = createIncident();
        network(Mode.CUT_RESPONSE);

        // when
        assertUnavailable(upload(incidentId, null));

        // then: el objeto ha quedado sin fila, y repetir la subida crea un unico adjunto
        assertThat(rowsIn(incidentId)).isZero();
        assertThat(newObjects()).hasSize(1);
        network(Mode.FORWARD);
        assertThat(upload(incidentId, null).getStatus()).isEqualTo(201);
        assertThat(rowsIn(incidentId)).isEqualTo(1);

        // la conciliacion respeta el plazo de gracia (24 h) y despues borra solo el sobrante
        reconciliation.reconcile();
        assertThat(newObjects()).hasSize(2);
        reconciliationInOneDay().reconcile();
        assertThat(newObjects()).containsOnlyKeys(storageKeyIn(incidentId));
    }

    /** La misma tarea con el reloj un dia despues: el instante en que S3 guardo el objeto no se puede cambiar. */
    private AttachmentReconciliationTask reconciliationInOneDay() {
        return new AttachmentReconciliationTask(attachmentRepository, storages, transactionManager,
                Clock.offset(Clock.systemUTC(), Duration.ofHours(25)), Duration.ofMinutes(2), Duration.ofMinutes(15),
                Duration.ofHours(24));
    }

    /**
     * Cambia el estado de la red entre peticiones. El cliente HTTP solo comprueba las conexiones guardadas que llevan mas
     * de 2 s sin usarse: hay que dejar pasar ese tiempo o la siguiente escritura saldria por una ya cortada, y su
     * resultado seria incierto.
     */
    private static void network(Mode mode) {
        if (proxy.mode(mode)) {
            await().pollDelay(Duration.ofMillis(2100)).until(() -> true);
        }
    }

    private long createIncident() throws Exception {
        MockHttpServletResponse response = mvc.perform(post("/api/v1/incidents")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "Farola rota", "latitude": 36.7196, "longitude": -4.4214, "locationSource": "MAP"}
                        """)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return idOf(response);
    }

    private MockHttpServletResponse upload(long incidentId, UUID key) throws Exception {
        byte[] jpeg = "xxxxfoto de prueba".getBytes(StandardCharsets.US_ASCII);
        jpeg[0] = (byte) 0xFF;
        jpeg[1] = (byte) 0xD8;
        jpeg[2] = (byte) 0xFF;
        jpeg[3] = (byte) 0xE0;
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/incidents/{id}/attachments", incidentId)
                .file(new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg));
        if (key != null) {
            request.header("Idempotency-Key", key.toString());
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse download(long attachmentId) throws Exception {
        return mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn().getResponse();
    }

    private static long idOf(MockHttpServletResponse response) throws Exception {
        return JsonPath.<Number>read(response.getContentAsString(), "$.id").longValue();
    }

    private static void assertUnavailable(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code"))
                .isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
    }

    private int rowsIn(long incidentId) {
        return jdbc.queryForObject("select count(*) from attachments where incident_id = ?", Integer.class, incidentId);
    }

    private int availableIn(long incidentId) {
        return jdbc.queryForObject("select count(*) from attachments where incident_id = ? and status = 'AVAILABLE'",
                Integer.class, incidentId);
    }

    private String storageKeyIn(long incidentId) {
        return jdbc.queryForObject("select storage_key from attachments where incident_id = ?", String.class, incidentId);
    }

    /** Objetos creados durante el test, con el instante en que se guardo cada uno. */
    private Map<String, Instant> newObjects() {
        Map<String, Instant> created = objects();
        created.keySet().removeAll(objectsBefore.keySet());
        return created;
    }

    private static Map<String, Instant> objects() {
        try (S3Client client = SeaweedFsContainer.shared().client()) {
            return client.listObjectsV2(request -> request.bucket(bucket)).contents().stream()
                    .collect(Collectors.toMap(S3Object::key, S3Object::lastModified));
        }
    }
}
