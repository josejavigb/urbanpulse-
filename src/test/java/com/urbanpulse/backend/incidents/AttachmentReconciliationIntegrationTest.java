package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.BackendApplication;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.AttachmentReconciliationTask.ReconciliationResult;
import com.urbanpulse.backend.incidents.domain.Attachment;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentObjectAlreadyExistsException;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.Operation;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.StoreTimeout;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Conciliacion de las subidas con clave (spec incidents/016, criterios 2, 5 y 6): PostgreSQL real, el proveedor
 * simulado (OBJECT) y el disco aislado. Tiene la misma configuracion que AttachmentUploadIntegrationTest para compartir
 * su contexto, y con el su base de datos y su doble: las aserciones miran las filas y los objetos de cada test, no
 * totales. El reloj es el real; el paso del tiempo se simula con los instantes de las filas y la antiguedad de los
 * objetos. Las clases del contexto se declaran en el mismo orden en que Spring las deduce para aquel test (la
 * aplicacion y su configuracion anidada): si no, la clave de la cache seria otra.
 */
@SpringBootTest(classes = {BackendApplication.class, AttachmentUploadIntegrationTest.ObjectStoreConfiguration.class},
        properties = {
        "urbanpulse.storage.active-location=OBJECT",
        "urbanpulse.storage.path=target/test-attachments-016",
        "urbanpulse.incidents.attachments.max-bytes-per-user-per-day=64KB"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AttachmentUploadIntegrationTest.ObjectStoreConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class AttachmentReconciliationIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(16500);
    /** Intento mas antiguo que reconcile-after (15 min): la conciliacion lo revisa. */
    private static final Duration STALE = Duration.ofMinutes(20);
    /** Intento dentro de upload-in-progress-timeout (2 min): la carga sigue activa. */
    private static final Duration RECENT = Duration.ofMinutes(1);
    private static final Duration VALID = Duration.ofHours(23);
    private static final Duration OLDER_THAN_GRACE = Duration.ofHours(25);
    private static final Duration WITHIN_GRACE = Duration.ofHours(23);

    /** Una fila de adjunto insertada por el test. */
    private record Row(long id, long incidentId, String storageKey) {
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
    private AttachmentReservations reservations;

    @Autowired
    private AttachmentReconciliationTask task;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${urbanpulse.storage.path}")
    private Path storagePath;

    @MockitoBean
    private CurrentUserService currentUserService;

    @BeforeEach
    void objectStoreStartsHealthy() {
        // El doble se comparte con AttachmentUploadIntegrationTest: ningun test hereda un fallo del anterior.
        objectStorage.recover();
    }

    @Test
    void reconcile_pendingWithMatchingObject_marksAvailable() {
        // given: una reserva PENDING cuyo intento vencio con el objeto guardado y correcto
        byte[] bytes = jpeg("guardada");
        Row row = reservation(AttachmentStatus.PENDING, bytes, STALE, VALID);
        objectStorage.store(row.storageKey(), new ByteArrayInputStream(bytes));

        // when
        ReconciliationResult result = task.reconcile();

        // then
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(result.published()).isPositive();
        assertThat(objectStorage.inspect(row.storageKey())).contains(contentOf(bytes));
    }

    @Test
    void reconcile_pendingWithoutObject_marksFailed() {
        // given: una reserva PENDING cuyo intento vencio sin llegar a guardar el objeto
        Row row = reservation(AttachmentStatus.PENDING, jpeg("perdida"), STALE, VALID);

        // when
        ReconciliationResult result = task.reconcile();

        // then
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.FAILED);
        assertThat(result.failed()).isPositive();
        assertThat(objectStorage.inspect(row.storageKey())).isEmpty();
    }

    @Test
    void reconcile_pendingOrFailedPastExpiry_marksExpired() {
        // given: una PENDING y una FAILED caducadas, y una FAILED todavia vigente
        Row pending = reservation(AttachmentStatus.PENDING, jpeg("pendiente caducada"), Duration.ofHours(25),
                Duration.ofHours(-1));
        Row failed = reservation(AttachmentStatus.FAILED, jpeg("fallida caducada"), Duration.ofHours(25),
                Duration.ofMinutes(-1));
        Row failedInTime = reservation(AttachmentStatus.FAILED, jpeg("fallida vigente"), STALE, VALID);

        // when
        ReconciliationResult result = task.reconcile();

        // then: EXPIRED es terminal; la vigente sigue FAILED para que se reintente con la misma clave
        assertThat(statusOf(pending)).isEqualTo(AttachmentStatus.EXPIRED);
        assertThat(statusOf(failed)).isEqualTo(AttachmentStatus.EXPIRED);
        assertThat(statusOf(failedInTime)).isEqualTo(AttachmentStatus.FAILED);
        assertThat(result.expired()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void reconcile_pendingWithOtherBytes_blocksAndLogsWithoutContent(CapturedOutput output) {
        // given: bajo la clave fisica de la reserva hay otros bytes
        Row row = reservation(AttachmentStatus.PENDING, jpeg("esperada"), STALE, VALID);
        String foreignContent = "CONTENIDO-AJENO-" + UUID.randomUUID();
        objectStorage.store(row.storageKey(), new ByteArrayInputStream(jpeg(foreignContent)));

        // when: dos pasadas
        ReconciliationResult first = task.reconcile();
        task.reconcile();

        // then: FAILED, nunca AVAILABLE, y el objeto no se borra porque la fila sigue viva
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.FAILED);
        assertThat(first.blocked()).isPositive();
        assertThat(objectStorage.inspect(row.storageKey())).isPresent();
        // el log identifica el adjunto y la incidencia, sin la clave fisica ni el contenido
        assertThat(output.getAll())
                .contains("adjunto " + row.id() + " de la incidencia " + row.incidentId())
                .doesNotContain(row.storageKey())
                .doesNotContain(foreignContent);
    }

    @Test
    void reconcile_orphanOlderThanGrace_isDeleted() throws IOException {
        // given: un objeto y un fichero sin fila, mas antiguos que la gracia
        String objectKey = orphanObject(OLDER_THAN_GRACE);
        Path file = orphanFile(OLDER_THAN_GRACE);

        // when
        ReconciliationResult result = task.reconcile();

        // then
        assertThat(objectStorage.inspect(objectKey)).isEmpty();
        assertThat(file).doesNotExist();
        assertThat(result.orphansDeleted()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void reconcile_orphanWithinGrace_isKept() throws IOException {
        // given: un objeto y un fichero sin fila, dentro de la gracia
        String objectKey = orphanObject(WITHIN_GRACE);
        Path file = orphanFile(WITHIN_GRACE);

        // when
        task.reconcile();

        // then
        assertThat(objectStorage.inspect(objectKey)).isPresent();
        assertThat(file).exists();
    }

    @Test
    void reconcile_activeReservationsAndReferencedObjects_areNotTouched() {
        // given: dos cargas activas (intento reciente), una con su objeto ya escrito y otra todavia sin el
        Row activeWithObject = reservation(AttachmentStatus.PENDING, jpeg("activa con objeto"), RECENT, VALID);
        objectStorage.store(activeWithObject.storageKey(), new ByteArrayInputStream(jpeg("activa con objeto")));
        Row activeWithoutObject = reservation(AttachmentStatus.PENDING, jpeg("activa sin objeto"), RECENT, VALID);
        // y objetos mas antiguos que la gracia referenciados por filas vivas: con reserva AVAILABLE y FAILED vigente,
        // y una subida sin clave
        Row available = reservation(AttachmentStatus.AVAILABLE, jpeg("disponible"), STALE, VALID);
        objectStorage.store(available.storageKey(), new ByteArrayInputStream(jpeg("disponible")));
        Row failed = reservation(AttachmentStatus.FAILED, jpeg("fallida"), STALE, VALID);
        objectStorage.store(failed.storageKey(), new ByteArrayInputStream(jpeg("fallida")));
        long legacyIncidentId = createIncidentFor(NEXT_USER.getAndIncrement());
        long legacyId = attachmentService.upload(legacyIncidentId, "image/jpeg",
                new ByteArrayInputStream(jpeg("sin clave"))).id();
        String legacyKey = attachmentRepository.findById(legacyId).orElseThrow().getStorageKey();
        List<String> referenced = List.of(activeWithObject.storageKey(), available.storageKey(), failed.storageKey(),
                legacyKey);
        referenced.forEach(key -> objectStorage.backdate(key, OLDER_THAN_GRACE));

        // when
        task.reconcile();

        // then: las cargas activas siguen PENDING, las demas filas no cambian y no se borra ningun objeto referenciado
        assertThat(statusOf(activeWithObject)).isEqualTo(AttachmentStatus.PENDING);
        assertThat(statusOf(activeWithoutObject)).isEqualTo(AttachmentStatus.PENDING);
        assertThat(statusOf(available)).isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(statusOf(failed)).isEqualTo(AttachmentStatus.FAILED);
        assertThat(attachmentRepository.findById(legacyId).orElseThrow().getStatus())
                .isEqualTo(AttachmentStatus.AVAILABLE);
        assertThat(referenced).allSatisfy(key -> assertThat(objectStorage.inspect(key)).isPresent());
        assertThat(objectStorage.inspect(activeWithoutObject.storageKey())).isEmpty();
    }

    @Test
    void reconcile_runTwice_leavesSameState() {
        // given: una reserva de cada caso y un huerfano antiguo
        byte[] bytes = jpeg("dos pasadas");
        Row matching = reservation(AttachmentStatus.PENDING, bytes, STALE, VALID);
        objectStorage.store(matching.storageKey(), new ByteArrayInputStream(bytes));
        Row missing = reservation(AttachmentStatus.PENDING, jpeg("dos pasadas sin objeto"), STALE, VALID);
        Row expired = reservation(AttachmentStatus.FAILED, jpeg("dos pasadas caducada"), Duration.ofHours(25),
                Duration.ofHours(-1));
        String orphan = orphanObject(OLDER_THAN_GRACE);
        task.reconcile();
        List<AttachmentStatus> afterFirst = List.of(statusOf(matching), statusOf(missing), statusOf(expired));
        int objectsAfterFirst = objectStorage.objectCount();

        // when
        ReconciliationResult second = task.reconcile();

        // then: la segunda pasada no cambia nada
        assertThat(afterFirst).containsExactly(AttachmentStatus.AVAILABLE, AttachmentStatus.FAILED,
                AttachmentStatus.EXPIRED);
        assertThat(second).isEqualTo(new ReconciliationResult(0, 0, 0, 0, 0));
        assertThat(List.of(statusOf(matching), statusOf(missing), statusOf(expired))).isEqualTo(afterFirst);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsAfterFirst);
        assertThat(objectStorage.inspect(orphan)).isEmpty();
        assertThat(objectStorage.inspect(matching.storageKey())).contains(contentOf(bytes));
    }

    @Test
    void reconcile_rowLockedElsewhere_isSkipped() throws Exception {
        // given: una reserva que se publicaria, pero cuya fila tiene bloqueada otra transaccion
        byte[] bytes = jpeg("bloqueada");
        Row row = reservation(AttachmentStatus.PENDING, bytes, STALE, VALID);
        objectStorage.store(row.storageKey(), new ByteArrayInputStream(bytes));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> holder = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForObject("select id from attachments where id = ? for update", Long.class, row.id());
            locked.countDown();
            awaitQuietly(release);
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

            // when
            task.reconcile();

            // then: se salta sin esperar al bloqueo y la fila sigue PENDING
            assertThat(statusOf(row)).isEqualTo(AttachmentStatus.PENDING);
        } finally {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
        // y la pasada siguiente, ya sin bloqueo, la resuelve
        task.reconcile();
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.AVAILABLE);
    }

    @Test
    void getUpload_afterReconciliation_returnsAvailableToAuthorAnd404ToOtherCitizen() throws Exception {
        // given: el caso 1: una primera foto AVAILABLE y una segunda subida incierta (el doble guarda y agota el tiempo)
        long author = NEXT_USER.getAndIncrement();
        long otherCitizen = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(author);
        assertThat(post(author, incidentId, UUID.randomUUID(), jpeg("primera")).getResponse().getStatus())
                .isEqualTo(201);
        objectStorage.timeOutOnStore(StoreTimeout.AFTER_WRITING);
        UUID key = UUID.randomUUID();
        assertThat(post(author, incidentId, key, jpeg("segunda")).getResponse().getStatus()).isEqualTo(202);
        objectStorage.recover();
        int storesBefore = objectStorage.calls(Operation.STORE);
        // el intento queda mas antiguo que reconcile-after
        jdbc.update("update attachments set attempted_at = attempted_at - interval '20 minutes' "
                + "where uploader_id = ? and incident_id = ? and idempotency_key = ?", author, incidentId, key);

        // when
        task.reconcile();
        MvcResult own = getUpload(author, incidentId, key);
        MvcResult othersView = getUpload(otherCitizen, incidentId, key);

        // then: el autor recibe AVAILABLE con el adjunto sin reenviar el fichero
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        String body = own.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.status")).isEqualTo("AVAILABLE");
        long attachmentId = attachmentRepository.findByUploaderIdAndIncidentIdAndIdempotencyKey(author, incidentId, key)
                .orElseThrow().getId();
        assertThat(JsonPath.<Number>read(body, "$.attachment.id").longValue()).isEqualTo(attachmentId);
        assertThat(objectStorage.calls(Operation.STORE)).isEqualTo(storesBefore);
        // otro ciudadano, con la misma clave, recibe 404
        assertThat(othersView.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(othersView.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("ATTACHMENT_UPLOAD_NOT_FOUND");
    }

    @Test
    void lateWrite_afterExpiry_isNeverPublishedAndIsSweptAfterGrace() {
        // given: una reserva que caduca sin objeto
        byte[] bytes = jpeg("tardia");
        Row row = reservation(AttachmentStatus.PENDING, bytes, Duration.ofHours(25), Duration.ofHours(-1));
        task.reconcile();
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.EXPIRED);

        // when: la escritura del intento llega tarde, aunque con los bytes esperados, y la subida intenta publicarla
        objectStorage.store(row.storageKey(), new ByteArrayInputStream(bytes));
        Attachment afterPublish = reservations.publish(row.id());
        task.reconcile();

        // then: EXPIRED es terminal y el objeto se conserva mientras dura la gracia
        assertThat(afterPublish.getStatus()).isEqualTo(AttachmentStatus.EXPIRED);
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.EXPIRED);
        assertThat(objectStorage.inspect(row.storageKey())).isPresent();

        // and when: pasa la gracia
        objectStorage.backdate(row.storageKey(), OLDER_THAN_GRACE);
        task.reconcile();

        // then: el objeto se borra y la fila sigue EXPIRED
        assertThat(objectStorage.inspect(row.storageKey())).isEmpty();
        assertThat(statusOf(row)).isEqualTo(AttachmentStatus.EXPIRED);
    }

    @Test
    void lateWrite_onAvailable_doesNotReplaceObject() throws Exception {
        // given: una subida con clave ya publicada
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        AttachmentUploadResponse uploaded = attachmentService.upload(incidentId, "image/jpeg",
                new ByteArrayInputStream(jpeg("publicada")), UUID.randomUUID());
        assertThat(uploaded.status()).isEqualTo(AttachmentStatus.AVAILABLE);
        Attachment published = attachmentRepository.findById(uploaded.attachment().id()).orElseThrow();
        StoredContent publishedContent = new StoredContent(published.getSizeBytes(), published.getSha256());

        // when: llega tarde una escritura con otra huella bajo la misma clave fisica
        Throwable lateWrite = catchThrowable(() -> objectStorage.store(published.getStorageKey(),
                new ByteArrayInputStream(jpeg("tardia con otra huella"))));
        task.reconcile();

        // then: no sustituye al objeto publicado, que se sigue descargando igual
        assertThat(lateWrite).isInstanceOf(AttachmentObjectAlreadyExistsException.class);
        assertThat(objectStorage.inspect(published.getStorageKey())).contains(publishedContent);
        assertThat(attachmentRepository.findById(published.getId()).orElseThrow().getStatus())
                .isEqualTo(AttachmentStatus.AVAILABLE);
        MvcResult download = download(user, published.getId());
        assertThat(download.getResponse().getStatus()).isEqualTo(200);
        assertThat(sha256Of(download.getResponse().getContentAsByteArray())).isEqualTo(published.getSha256());
    }

    // Inserta por JDBC una fila con reserva (clave, huella y plazos) en el estado pedido, sin escribir su objeto: el
    // intento empezo hace attemptedAgo y la reserva caduca dentro de expiresIn (negativo: ya caduco).
    private Row reservation(AttachmentStatus status, byte[] expected, Duration attemptedAgo, Duration expiresIn) {
        long user = NEXT_USER.getAndIncrement();
        long incidentId = createIncidentFor(user);
        String storageKey = UUID.randomUUID().toString();
        String sha256 = sha256Of(expected);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        long id = jdbc.queryForObject("""
                insert into attachments (incident_id, uploader_id, storage_key, storage_location, content_type,
                                         size_bytes, sha256, created_at, status, idempotency_key, received_sha256,
                                         attempted_at, expires_at)
                values (?, ?, ?, 'OBJECT', 'image/jpeg', ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, incidentId, user, storageKey, expected.length, sha256, now.minus(attemptedAgo),
                status.name(), UUID.randomUUID(), sha256, now.minus(attemptedAgo), now.plus(expiresIn));
        return new Row(id, incidentId, storageKey);
    }

    private AttachmentStatus statusOf(Row row) {
        return AttachmentStatus.valueOf(
                jdbc.queryForObject("select status from attachments where id = ?", String.class, row.id()));
    }

    // Objeto sin fila en el doble, guardado hace age
    private String orphanObject(Duration age) {
        String key = UUID.randomUUID().toString();
        objectStorage.store(key, new ByteArrayInputStream(jpeg("huerfano")));
        objectStorage.backdate(key, age);
        return key;
    }

    // Fichero sin fila en el directorio aislado de este contexto, modificado hace age
    private Path orphanFile(Duration age) throws IOException {
        Path file = storagePath.resolve(UUID.randomUUID().toString());
        Files.write(file, jpeg("huerfano en disco"));
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
        return file;
    }

    private static StoredContent contentOf(byte[] bytes) {
        return new StoredContent(bytes.length, sha256Of(bytes));
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            // Con tope: si la conciliacion esperase al bloqueo, el test fallaria en vez de colgarse.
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

    // Subida por HTTP como el usuario indicado, con la cabecera Idempotency-Key
    private MvcResult post(long userId, long incidentId, UUID key, byte[] bytes) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", bytes);
        return mvc.perform(multipart("/api/v1/incidents/{id}/attachments", incidentId).file(file)
                .header("Idempotency-Key", key.toString())).andReturn();
    }

    private MvcResult getUpload(long userId, long incidentId, UUID key) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get("/api/v1/incidents/{id}/attachment-uploads/{key}", incidentId, key)).andReturn();
    }

    private MvcResult download(long userId, long attachmentId) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();
    }

    private static String sha256Of(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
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
