package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.Operation;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.StoreTimeout;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Subida fiable de adjuntos de punta a punta (spec incidents/016): PostgreSQL real, HTTP real con MockMvc y el
 * proveedor simulado (OBJECT) como almacen activo. Contexto propio, con su directorio de almacenamiento aislado.
 */
@SpringBootTest(properties = {
        "urbanpulse.storage.active-location=OBJECT",
        "urbanpulse.storage.path=target/test-attachments-016",
        "urbanpulse.incidents.attachments.max-bytes-per-user-per-day=64KB"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AttachmentUploadIntegrationTest.ObjectStoreConfiguration.class})
class AttachmentUploadIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(16000);
    private static final String LIST_URL = "/api/v1/incidents/{id}/attachments";
    private static final String CONTENT_URL = "/api/v1/attachments/{id}/content";

    /** Registra el doble como el almacen OBJECT de este contexto; ningun otro contexto lo recoge. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ObjectStoreConfiguration {

        @Bean
        InMemoryObjectAttachmentStorage objectStorage() {
            return new InMemoryObjectAttachmentStorage();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private InMemoryObjectAttachmentStorage objectStorage;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttachmentService attachmentService;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    @BeforeEach
    void objectStoreStartsHealthy() {
        // El doble se comparte entre los tests del contexto: ninguno hereda un fallo del anterior.
        objectStorage.recover();
    }

    @Test
    void listAndDownload_skipPendingFailedAndExpiredRows() throws Exception {
        // given: una incidencia con una fila en cada estado, todas con su objeto ya escrito
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        byte[] availableBytes = jpeg("disponible");
        long availableId = insertRow(incidentId, user, AttachmentStatus.AVAILABLE, availableBytes);
        List<Long> unavailableIds = List.of(AttachmentStatus.PENDING, AttachmentStatus.FAILED,
                AttachmentStatus.EXPIRED).stream()
                .map(status -> insertRow(incidentId, user, status, jpeg(status.name()))).toList();
        int loadsBefore = objectStorage.calls(Operation.LOAD);

        // when
        String list = list(user, incidentId).getResponse().getContentAsString();
        MvcResult availableDownload = download(user, availableId);
        int loadsAfterAvailable = objectStorage.calls(Operation.LOAD);
        List<MvcResult> unavailableDownloads = unavailableIds.stream().map(id -> download(user, id)).toList();

        // then: el listado solo da la AVAILABLE y la descarga solo sirve esa
        List<Number> ids = JsonPath.read(list, "$.items[*].id");
        assertThat(ids.stream().map(Number::longValue)).containsExactly(availableId);
        assertThat(availableDownload.getResponse().getStatus()).isEqualTo(200);
        assertThat(availableDownload.getResponse().getContentAsByteArray()).isEqualTo(availableBytes);
        assertThat(loadsAfterAvailable).isEqualTo(loadsBefore + 1);
        // las demas dan 404 ATTACHMENT_NOT_FOUND sin llegar a consultar el almacen
        assertThat(unavailableDownloads).hasSize(3).allSatisfy(result -> {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("ATTACHMENT_NOT_FOUND");
        });
        assertThat(objectStorage.calls(Operation.LOAD)).isEqualTo(loadsAfterAvailable);
    }

    @Test
    void upload_sameKeyOtherBytes_throwsReusedWithoutWriting() {
        // given: una subida con clave ya confirmada
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        AttachmentUploadResponse first = uploadWithKey(incidentId, key, jpeg("primera"));
        assertThat(first.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        int storesBefore = objectStorage.calls(Operation.STORE);
        int objectsBefore = objectStorage.objectCount();

        // when: la misma clave con otros bytes
        IdempotencyKeyReusedException exception = catchThrowableOfType(
                () -> uploadWithKey(incidentId, key, jpeg("otra")), IdempotencyKeyReusedException.class);

        // then: 409 sin escribir y la primera subida no cambia
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        Attachment row = attachmentRepository.findByUploaderIdAndIncidentIdAndIdempotencyKey(user, incidentId, key)
                .orElseThrow();
        assertThat(row.getId()).isEqualTo(first.attachment().id());
        assertThat(row.getStatus()).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(rowsOf(incidentId)).isEqualTo(1);
    }

    @Test
    void upload_sameKeyWhileRowLockedByAnotherTransaction_throwsInProgress() throws Exception {
        // given: una reserva FAILED (sin bloqueo, se reintentaria) cuya fila tiene bloqueada otra transaccion
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("bloqueada");
        insertRow(incidentId, user, AttachmentStatus.FAILED, key, bytes, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(10));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> holder = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForObject("select id from attachments where idempotency_key = ? for update", Long.class, key);
            locked.countDown();
            awaitQuietly(release);
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            int storesBefore = objectStorage.calls(Operation.STORE);

            // when
            IdempotencyKeyInProgressException exception = catchThrowableOfType(
                    () -> uploadWithKey(incidentId, key, bytes), IdempotencyKeyInProgressException.class);

            // then: 409 al momento, sin esperar al bloqueo ni escribir
            assertThat(exception).isNotNull();
            assertThat(exception.code()).isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
            assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        } finally {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
        assertThat(statusOf(user, incidentId, key)).isEqualTo(AttachmentStatus.FAILED);
    }

    @Test
    void upload_sameKeyWithinAttemptLease_throwsInProgress() {
        // given: una reserva PENDING cuyo intento empezo hace un minuto (el plazo es de 2)
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("en curso");
        insertRow(incidentId, user, AttachmentStatus.PENDING, key, bytes, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        int storesBefore = objectStorage.calls(Operation.STORE);
        int inspectsBefore = objectStorage.calls(Operation.INSPECT);

        // when
        IdempotencyKeyInProgressException exception = catchThrowableOfType(
                () -> uploadWithKey(incidentId, key, bytes), IdempotencyKeyInProgressException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(objectStorage.calls(Operation.INSPECT)).isEqualTo(inspectsBefore);
        assertThat(statusOf(user, incidentId, key)).isEqualTo(AttachmentStatus.PENDING);
    }

    @Test
    void upload_expiredKey_throwsUploadExpired() {
        // given
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("caducada");
        insertRow(incidentId, user, AttachmentStatus.EXPIRED, key, bytes, OffsetDateTime.now(ZoneOffset.UTC).minusHours(25));
        int storesBefore = objectStorage.calls(Operation.STORE);

        // when
        AttachmentUploadExpiredException exception = catchThrowableOfType(
                () -> uploadWithKey(incidentId, key, bytes), AttachmentUploadExpiredException.class);

        // then: EXPIRED es terminal (C2)
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_UPLOAD_EXPIRED");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(statusOf(user, incidentId, key)).isEqualTo(AttachmentStatus.EXPIRED);
    }

    @Test
    void upload_secondPhotoTimesOutAfterStoring_returns202PendingAndKeepsIncidentAndFirstPhoto() throws Exception {
        // given: una incidencia con una primera foto AVAILABLE
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        MvcResult first = post(user, incidentId, UUID.randomUUID(), jpeg("primera"));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        long firstId = JsonPath.<Number>read(first.getResponse().getContentAsString(), "$.id").longValue();
        IncidentResponse incidentBefore = incidentService.findForCurrentUser(incidentId);
        int objectsBefore = objectStorage.objectCount();
        // el doble guarda los bytes y despues agota el tiempo: el resultado es incierto
        objectStorage.timeOutOnStore(StoreTimeout.AFTER_WRITING);
        UUID key = UUID.randomUUID();

        // when
        MvcResult second = post(user, incidentId, key, jpeg("segunda"));

        // then: 202 con la operacion PENDING y su Location
        assertThat(second.getResponse().getStatus()).isEqualTo(202);
        assertThat(second.getResponse().getHeader("Location"))
                .endsWith("/api/v1/incidents/" + incidentId + "/attachment-uploads/" + key);
        String body = second.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.idempotencyKey")).isEqualTo(key.toString());
        assertThat(JsonPath.<String>read(body, "$.status")).isEqualTo("PENDING");
        // la incidencia y la primera foto no cambian, y el listado solo muestra la primera
        assertThat(incidentService.findForCurrentUser(incidentId)).isEqualTo(incidentBefore);
        List<Number> ids = JsonPath.read(list(user, incidentId).getResponse().getContentAsString(), "$.items[*].id");
        assertThat(ids.stream().map(Number::longValue)).containsExactly(firstId);
        assertThat(statusOf(user, incidentId, key)).isEqualTo(AttachmentStatus.PENDING);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore + 1);
    }

    @Test
    void upload_sameKeySameBytes_returns201SameAttachmentWithoutWriting() throws Exception {
        // given
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("repetida");
        MvcResult first = post(user, incidentId, key, bytes);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        int rowsBefore = rowsOf(incidentId);
        int objectsBefore = objectStorage.objectCount();
        int storesBefore = objectStorage.calls(Operation.STORE);

        // when
        MvcResult repeated = post(user, incidentId, key, bytes);

        // then: el mismo adjunto, sin filas ni objetos nuevos y sin escribir
        assertThat(repeated.getResponse().getStatus()).isEqualTo(201);
        assertThat(repeated.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(repeated.getResponse().getHeader("Location")).isEqualTo(first.getResponse().getHeader("Location"));
        assertThat(rowsOf(incidentId)).isEqualTo(rowsBefore);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
    }

    @Test
    void upload_sameKeyOtherBytes_returns409ReusedWithoutWriting() throws Exception {
        // given
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        assertThat(post(user, incidentId, key, jpeg("original")).getResponse().getStatus()).isEqualTo(201);
        int rowsBefore = rowsOf(incidentId);
        int objectsBefore = objectStorage.objectCount();
        int storesBefore = objectStorage.calls(Operation.STORE);

        // when
        MvcResult reused = post(user, incidentId, key, jpeg("distinta"));

        // then
        assertThat(reused.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(reused.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(rowsOf(incidentId)).isEqualTo(rowsBefore);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
    }

    @Test
    void upload_sameKeyWhileInProgress_returns409InProgress() throws Exception {
        // given: una reserva PENDING cuyo intento empezo hace un minuto (el plazo es de 2)
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("en curso");
        insertRow(incidentId, user, AttachmentStatus.PENDING, key, bytes, OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        int storesBefore = objectStorage.calls(Operation.STORE);

        // when
        MvcResult inProgress = post(user, incidentId, key, bytes);

        // then
        assertThat(inProgress.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(inProgress.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(statusOf(user, incidentId, key)).isEqualTo(AttachmentStatus.PENDING);
    }

    @Test
    void upload_sameKeyOtherUser_isAnIndependentUpload() throws Exception {
        // given: dos ciudadanos con la misma clave, cada uno en su incidencia
        long userA = NEXT_USER.getAndIncrement();
        long incidentA = createIncidentFor(userA);
        long userB = NEXT_USER.getAndIncrement();
        long incidentB = createIncidentFor(userB);
        UUID key = UUID.randomUUID();
        byte[] bytes = jpeg("misma clave");

        // when
        MvcResult uploadA = post(userA, incidentA, key, bytes);
        MvcResult uploadB = post(userB, incidentB, key, bytes);

        // then: dos adjuntos distintos, cada uno con su fila y su objeto
        assertThat(uploadA.getResponse().getStatus()).isEqualTo(201);
        assertThat(uploadB.getResponse().getStatus()).isEqualTo(201);
        long idA = JsonPath.<Number>read(uploadA.getResponse().getContentAsString(), "$.id").longValue();
        long idB = JsonPath.<Number>read(uploadB.getResponse().getContentAsString(), "$.id").longValue();
        assertThat(idA).isNotEqualTo(idB);
        assertThat(statusOf(userA, incidentA, key)).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(statusOf(userB, incidentB, key)).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(jdbc.queryForObject("select count(distinct storage_key) from attachments where idempotency_key = ?",
                Integer.class, key)).isEqualTo(2);
    }

    @Test
    void getUpload_asOtherCitizenOrUnknownKey_returns404AttachmentUploadNotFound() throws Exception {
        // given: una subida del ciudadano A
        long userA = NEXT_USER.getAndIncrement();
        long incidentA = createIncidentFor(userA);
        long userB = NEXT_USER.getAndIncrement();
        UUID key = UUID.randomUUID();
        assertThat(post(userA, incidentA, key, jpeg("de A")).getResponse().getStatus()).isEqualTo(201);

        // when / then: el autor la consulta sin reenviar el fichero
        MvcResult own = getUpload(userA, incidentA, key);
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(own.getResponse().getContentAsString(), "$.status")).isEqualTo("AVAILABLE");
        assertThat(JsonPath.<Number>read(own.getResponse().getContentAsString(), "$.attachment.id")).isNotNull();
        // otro ciudadano con la misma clave, y el autor con una clave que no existe: el mismo 404
        for (MvcResult notFound : List.of(getUpload(userB, incidentA, key), getUpload(userA, incidentA, UUID.randomUUID()))) {
            assertThat(notFound.getResponse().getStatus()).isEqualTo(404);
            assertThat(JsonPath.<String>read(notFound.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("ATTACHMENT_UPLOAD_NOT_FOUND");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void upload_jpegAndPngWithGps_storeAndDownloadWithoutMetadata(boolean withKey) throws Exception {
        // given: una JPEG y una PNG con GPS en sus metadatos, subidas con y sin Idempotency-Key
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        byte[] jpeg = PhotoFixtures.jpegWithGpsAndXmp();
        byte[] png = PhotoFixtures.pngWithExifAndText();

        for (Object[] photo : new Object[][] {{"image/jpeg", "foto.jpg", jpeg}, {"image/png", "foto.png", png}}) {
            byte[] original = (byte[]) photo[2];
            UUID key = withKey ? UUID.randomUUID() : null;

            // when
            MvcResult uploaded = postFile(user, incidentId, (String) photo[0], (String) photo[1], original, key);

            // then: 201 y el objeto guardado y la descarga no llevan Exif, GPS ni XMP ni texto
            assertThat(uploaded.getResponse().getStatus()).isEqualTo(201);
            String body = uploaded.getResponse().getContentAsString();
            long id = JsonPath.<Number>read(body, "$.id").longValue();
            byte[] downloaded = download(user, id).getResponse().getContentAsByteArray();
            for (String marker : List.of(PhotoFixtures.EXIF_MARKER, PhotoFixtures.GPS_MARKER, PhotoFixtures.XMP_MARKER,
                    PhotoFixtures.PNG_TEXT_MARKER, "eXIf", "tEXt")) {
                assertThat(PhotoFixtures.contains(downloaded, marker)).as(photo[1] + " " + marker).isFalse();
            }
            // la imagen se ve igual, y la huella y el tamano son los de los bytes saneados
            assertThat(PhotoFixtures.pixelsOf(downloaded)).isEqualTo(PhotoFixtures.pixelsOf(original));
            assertThat(downloaded.length).isLessThan(original.length);
            assertThat(JsonPath.<String>read(body, "$.sha256")).isEqualTo(sha256Of(downloaded));
            assertThat(JsonPath.<Number>read(body, "$.sizeBytes").intValue()).isEqualTo(downloaded.length);
            String storageKey = jdbc.queryForObject("select storage_key from attachments where id = ?", String.class, id);
            assertThat(objectStorage.load(storageKey).getContentAsByteArray()).isEqualTo(downloaded);
            if (withKey) {
                // la fila guarda la huella de lo recibido, distinta de la del objeto saneado
                String receivedSha256 = jdbc.queryForObject(
                        "select received_sha256 from attachments where id = ?", String.class, id);
                assertThat(receivedSha256).isEqualTo(sha256Of(original)).isNotEqualTo(sha256Of(downloaded));
                // repetir la subida con la misma clave y los mismos bytes recibidos devuelve el mismo adjunto
                MvcResult repeated = postFile(user, incidentId, (String) photo[0], (String) photo[1], original, key);
                assertThat(repeated.getResponse().getStatus()).isEqualTo(201);
                assertThat(repeated.getResponse().getContentAsString()).isEqualTo(body);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void upload_overMaxPerIncident_returns422BeforeContactingStorage(boolean withKey) throws Exception {
        // given: una incidencia con el maximo de 10 adjuntos entre AVAILABLE y PENDING
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        for (int i = 0; i < 8; i++) {
            insertRow(incidentId, user, AttachmentStatus.AVAILABLE, jpeg("disponible " + i));
        }
        for (int i = 0; i < 2; i++) {
            insertRow(incidentId, user, AttachmentStatus.PENDING, jpeg("pendiente " + i));
        }
        int rowsBefore = rowsOf(incidentId);
        int storesBefore = objectStorage.calls(Operation.STORE);
        int inspectsBefore = objectStorage.calls(Operation.INSPECT);
        int objectsBefore = objectStorage.objectCount();

        // when
        MvcResult result = postFile(user, incidentId, "image/jpeg", "foto.jpg", jpeg("la numero once"),
                withKey ? UUID.randomUUID() : null);

        // then: 422 sin contactar con el almacen ni crear fila
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(objectStorage.calls(Operation.INSPECT)).isEqualTo(inspectsBefore);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        assertThat(rowsOf(incidentId)).isEqualTo(rowsBefore);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void upload_overDailyBytes_returns422BeforeContactingStorage(boolean withKey) throws Exception {
        // given: el usuario ya subio 40 KB hoy en otra incidencia y el limite diario de este contexto es de 64 KB
        long user = NEXT_USER.getAndIncrement();
        long otherIncident = createIncidentFor(user);
        insertRow(otherIncident, user, AttachmentStatus.AVAILABLE, jpeg("x".repeat(40_000)));
        long incidentId = createIncidentFor(user);
        int rowsBefore = rowsOf(incidentId);
        int storesBefore = objectStorage.calls(Operation.STORE);
        int inspectsBefore = objectStorage.calls(Operation.INSPECT);

        // when: otros 30 KB superan el limite
        MvcResult result = postFile(user, incidentId, "image/jpeg", "foto.jpg", jpeg("y".repeat(30_000)),
                withKey ? UUID.randomUUID() : null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        assertThat(objectStorage.calls(Operation.INSPECT)).isEqualTo(inspectsBefore);
        assertThat(rowsOf(incidentId)).isEqualTo(rowsBefore);
        // y un fichero que cabe en lo que queda del dia si se acepta
        MvcResult fits = postFile(user, incidentId, "image/jpeg", "foto.jpg", jpeg("z".repeat(10_000)), null);
        assertThat(fits.getResponse().getStatus()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void upload_failedAndExpiredRows_doNotCountTowardsQuota(boolean withKey) throws Exception {
        // given: diez filas FAILED o EXPIRED en la incidencia, dos de ellas de 40 KB (80 KB, mas que el limite diario)
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        for (int i = 0; i < 4; i++) {
            insertRow(incidentId, user, AttachmentStatus.FAILED, jpeg("fallida " + i));
            insertRow(incidentId, user, AttachmentStatus.EXPIRED, jpeg("caducada " + i));
        }
        insertRow(incidentId, user, AttachmentStatus.FAILED, jpeg("x".repeat(40_000)));
        insertRow(incidentId, user, AttachmentStatus.EXPIRED, jpeg("y".repeat(40_000)));

        // when
        MvcResult result = postFile(user, incidentId, "image/jpeg", "foto.jpg", jpeg("cabe"),
                withKey ? UUID.randomUUID() : null);

        // then: no cuentan ni por incidencia ni por bytes
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(rowsOf(incidentId)).isEqualTo(11);
    }

    /**
     * Fichero real de prueba: {@code src/test/resources/incidents/attachments/sample.mov}, un MOV de QuickTime de
     * 0,2 s y 16x16 (5 fotogramas grises MJPEG), sin audio ni datos personales, de menos de 5 KB. Empieza por
     * {@code ftyp} con la marca principal {@code qt  }. Se genero con ffmpeg en Docker, donde {@code <directorio>} es
     * la ruta absoluta de esa carpeta:
     * <pre>
     * docker run --rm -v "&lt;directorio&gt;:/out" linuxserver/ffmpeg -y -f lavfi -i color=c=gray:s=16x16:d=0.2 -an
     *     -c:v mjpeg -t 0.2 -brand qt -f mov /out/sample.mov
     * </pre>
     */
    @Test
    void upload_realSmallMov_returns201AndDownloadsSameBytes() throws Exception {
        // given: el MOV real, declarado como video/quicktime
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        byte[] mov = new ClassPathResource("incidents/attachments/sample.mov").getContentAsByteArray();
        assertThat(mov.length).isLessThan(5 * 1024);

        // when
        MvcResult uploaded = postFile(user, incidentId, "video/quicktime", "clip.mov", mov, null);

        // then: se acepta como video/quicktime y se descarga tal cual, sin sanear
        assertThat(uploaded.getResponse().getStatus()).isEqualTo(201);
        String body = uploaded.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.contentType")).isEqualTo("video/quicktime");
        assertThat(JsonPath.<Number>read(body, "$.sizeBytes").intValue()).isEqualTo(mov.length);
        assertThat(JsonPath.<String>read(body, "$.sha256")).isEqualTo(sha256Of(mov));
        long id = JsonPath.<Number>read(body, "$.id").longValue();
        MvcResult download = download(user, id);
        assertThat(download.getResponse().getStatus()).isEqualTo(200);
        assertThat(download.getResponse().getContentType()).isEqualTo("video/quicktime");
        assertThat(download.getResponse().getHeader("Content-Disposition")).contains(".mov");
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(mov);
    }

    @Test
    void upload_realMovDeclaredAsMp4_returns422TypeNotAllowed() throws Exception {
        // given: el MOV real, declarado como video/mp4
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        byte[] mov = new ClassPathResource("incidents/attachments/sample.mov").getContentAsByteArray();

        // when
        MvcResult result = postFile(user, incidentId, "video/mp4", "clip.mp4", mov, null);

        // then: el tipo detectado (MOV) no coincide con el declarado
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("ATTACHMENT_TYPE_NOT_ALLOWED");
    }

    private AttachmentUploadResponse uploadWithKey(long incidentId, UUID key, byte[] bytes) {
        return attachmentService.upload(incidentId, "image/jpeg", new ByteArrayInputStream(bytes), key);
    }

    private AttachmentStatus statusOf(long uploaderId, long incidentId, UUID key) {
        return attachmentRepository.findByUploaderIdAndIncidentIdAndIdempotencyKey(uploaderId, incidentId, key)
                .orElseThrow().getStatus();
    }

    private int rowsOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from attachments where incident_id = ?", Integer.class, incidentId);
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            // Con tope: si el bloqueo no se detectara, la subida esperaria y el test fallaria en vez de colgarse.
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private long createIncidentFor(long userId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    // Inserta la fila por JDBC en el estado pedido y deja su objeto en el almacen. Las filas con reserva llevan
    // clave, huella recibida y plazos, como exige el check de la tabla.
    private long insertRow(long incidentId, long uploaderId, AttachmentStatus status, byte[] bytes) {
        boolean reserved = status != AttachmentStatus.AVAILABLE;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return insertRow(incidentId, uploaderId, status, reserved ? UUID.randomUUID() : null, bytes, now.minusMinutes(1));
    }

    // Igual, con la clave de idempotencia (nula sin reserva) y el inicio del intento indicados.
    private long insertRow(long incidentId, long uploaderId, AttachmentStatus status, UUID idempotencyKey,
                           byte[] bytes, OffsetDateTime attemptedAt) {
        String storageKey = UUID.randomUUID().toString();
        StoredContent stored = objectStorage.store(storageKey, new ByteArrayInputStream(bytes));
        boolean reserved = idempotencyKey != null;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return jdbc.queryForObject("""
                insert into attachments (incident_id, uploader_id, storage_key, storage_location, content_type,
                                         size_bytes, sha256, created_at, status, idempotency_key, received_sha256,
                                         attempted_at, expires_at)
                values (?, ?, ?, 'OBJECT', 'image/jpeg', ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, incidentId, uploaderId, storageKey, stored.sizeBytes(), stored.sha256(),
                now.minusMinutes(1), status.name(), idempotencyKey,
                reserved ? stored.sha256() : null, reserved ? attemptedAt : null,
                reserved ? now.plusHours(24) : null);
    }

    // Subida por HTTP como el usuario indicado, con la cabecera Idempotency-Key
    private MvcResult post(long userId, long incidentId, UUID key, byte[] bytes) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", bytes);
        return mvc.perform(multipart("/api/v1/incidents/{id}/attachments", incidentId).file(file)
                .header("Idempotency-Key", key.toString())).andReturn();
    }

    // Subida por HTTP del tipo indicado, con Idempotency-Key solo si se da una clave
    private MvcResult postFile(long userId, long incidentId, String contentType, String filename, byte[] bytes,
                               UUID key) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        MockMultipartFile file = new MockMultipartFile("file", filename, contentType, bytes);
        var request = multipart("/api/v1/incidents/{id}/attachments", incidentId).file(file);
        if (key != null) {
            request.header("Idempotency-Key", key.toString());
        }
        return mvc.perform(request).andReturn();
    }

    private static String sha256Of(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private MvcResult getUpload(long userId, long incidentId, UUID key) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get("/api/v1/incidents/{id}/attachment-uploads/{key}", incidentId, key)).andReturn();
    }

    private MvcResult list(long userId, long incidentId) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get(LIST_URL, incidentId)).andReturn();
    }

    private MvcResult download(long userId, long attachmentId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        try {
            return mvc.perform(get(CONTENT_URL, attachmentId)).andReturn();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] jpeg(String content) {
        byte[] header = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = Arrays.copyOf(header, header.length + data.length);
        System.arraycopy(data, 0, bytes, header.length, data.length);
        return bytes;
    }
}
