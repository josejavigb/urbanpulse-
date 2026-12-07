package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.Operation;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ubicacion de cada adjunto de punta a punta (spec incidents/013, criterios 3 a 8): el almacen activo es el proveedor
 * simulado (OBJECT) y los adjuntos anteriores siguen en el disco (LOCAL). PostgreSQL real, HTTP real con MockMvc.
 * Contexto aparte de AttachmentIntegrationTest, que sigue con el disco como activo.
 */
@SpringBootTest(properties = "urbanpulse.storage.active-location=OBJECT")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AttachmentStorageLocationIntegrationTest.ObjectStoreConfiguration.class})
class AttachmentStorageLocationIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(7000);
    private static final String UPLOAD_URL = "/api/v1/incidents/{id}/attachments";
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
    private AttachmentService attachmentService;

    @Autowired
    private InMemoryObjectAttachmentStorage objectStorage;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Value("${urbanpulse.storage.path}")
    private Path configuredStorageRoot;

    private final List<Path> legacyFiles = new ArrayList<>();

    @BeforeEach
    void objectStoreStartsHealthy() {
        // El doble se comparte entre los tests del contexto: ninguno hereda un fallo del anterior.
        objectStorage.recover();
    }

    @AfterEach
    void removeLegacyFiles() throws IOException {
        objectStorage.recover();
        for (Path file : legacyFiles) {
            Files.deleteIfExists(file);
        }
        legacyFiles.clear();
    }

    @Test
    void upload_withActiveObject_keepsLegacyLocalAttachmentAndBothDownloadWithOwnBytes() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        byte[] legacyBytes = jpeg("anterior en disco");
        byte[] newBytes = jpeg("nuevo en el almacen de objetos");
        long legacyId = insertLegacyLocalAttachment(incidentId, user, legacyBytes);

        // when
        long newId = uploadAndGetId(user, incidentId, newBytes);
        String list = list(user, incidentId).getResponse().getContentAsString();
        int objectLoadsBefore = objectStorage.calls(Operation.LOAD);
        MvcResult legacyDownload = download(user, legacyId);
        int objectLoadsAfterLegacy = objectStorage.calls(Operation.LOAD);
        MvcResult newDownload = download(user, newId);

        // then: la fila nueva queda en OBJECT, la anterior sigue en LOCAL
        assertThat(locationOf(newId)).isEqualTo("OBJECT");
        assertThat(locationOf(legacyId)).isEqualTo("LOCAL");
        // el listado devuelve los dos, con el SHA-256 de cada uno
        List<Number> ids = JsonPath.read(list, "$.items[*].id");
        assertThat(ids.stream().map(Number::longValue)).containsExactlyInAnyOrder(legacyId, newId);
        assertThat(sha256In(list, newId)).isEqualTo(sha256Hex(newBytes));
        assertThat(sha256In(list, legacyId)).isEqualTo(sha256Hex(legacyBytes));
        // cada descarga lee de su almacen y coincide en bytes y SHA-256
        assertThat(legacyDownload.getResponse().getStatus()).isEqualTo(200);
        assertThat(legacyDownload.getResponse().getContentAsByteArray()).isEqualTo(legacyBytes);
        assertThat(sha256Hex(legacyDownload.getResponse().getContentAsByteArray()))
                .isEqualTo(sha256In(list, legacyId));
        assertThat(objectLoadsAfterLegacy).as("la descarga del adjunto LOCAL no toca el almacen de objetos")
                .isEqualTo(objectLoadsBefore);
        assertThat(newDownload.getResponse().getStatus()).isEqualTo(200);
        assertThat(newDownload.getResponse().getContentAsByteArray()).isEqualTo(newBytes);
        assertThat(sha256Hex(newDownload.getResponse().getContentAsByteArray())).isEqualTo(sha256In(list, newId));
        assertThat(objectStorage.calls(Operation.LOAD)).isEqualTo(objectLoadsAfterLegacy + 1);
        // el nuevo no se escribio en el disco
        assertThat(Files.exists(storageRoot().resolve(storageKeyOf(newId)))).isFalse();
    }

    @Test
    void download_asOtherCitizen_returns404ForLocalAndObjectWithoutTouchingStorage() throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long staff = nextUser();
        long incidentId = createIncidentFor(owner);
        byte[] legacyBytes = jpeg("anterior en disco");
        byte[] newBytes = jpeg("nuevo en el almacen de objetos");
        long legacyId = insertLegacyLocalAttachment(incidentId, owner, legacyBytes);
        long newId = uploadAndGetId(owner, incidentId, newBytes);
        int loadsBefore = objectStorage.calls(Operation.LOAD);

        // when
        as(other, Role.CITIZEN);
        MvcResult othersLocal = mvc.perform(get(CONTENT_URL, legacyId)).andReturn();
        MvcResult othersObject = mvc.perform(get(CONTENT_URL, newId)).andReturn();

        // then: 404 ATTACHMENT_NOT_FOUND y el almacen de objetos no llega a consultarse
        for (MvcResult result : List.of(othersLocal, othersObject)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("ATTACHMENT_NOT_FOUND");
        }
        assertThat(objectStorage.calls(Operation.LOAD)).isEqualTo(loadsBefore);

        // y el dueno y el personal si los descargan
        as(owner, Role.CITIZEN);
        assertThat(mvc.perform(get(CONTENT_URL, legacyId)).andReturn().getResponse().getContentAsByteArray())
                .isEqualTo(legacyBytes);
        assertThat(mvc.perform(get(CONTENT_URL, newId)).andReturn().getResponse().getContentAsByteArray())
                .isEqualTo(newBytes);
        as(staff, Role.OPERATOR);
        assertThat(mvc.perform(get(CONTENT_URL, legacyId)).andReturn().getResponse().getContentAsByteArray())
                .isEqualTo(legacyBytes);
        assertThat(mvc.perform(get(CONTENT_URL, newId)).andReturn().getResponse().getContentAsByteArray())
                .isEqualTo(newBytes);
    }

    @Test
    void upload_whenStoreFails_returns503AndKeepsIncidentAndFirstAttachment() throws Exception {
        // given: una incidencia con un adjunto ya guardado
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        byte[] firstBytes = jpeg("primero");
        long firstId = uploadAndGetId(user, incidentId, firstBytes);
        Map<String, Object> incidentBefore = incidentRow(incidentId);
        Map<String, Object> firstBefore = attachmentRow(firstId);
        int rowsBefore = countRows(incidentId);
        int objectsBefore = objectStorage.objectCount();
        objectStorage.failOn(Operation.STORE);

        // when
        MvcResult failed = upload(user, incidentId, jpeg("segundo"));

        // then: 503 ProblemDetail reconocible y nada guardado
        assertStorageUnavailable(failed);
        assertThat(countRows(incidentId)).isEqualTo(rowsBefore);
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        assertThat(incidentRow(incidentId)).isEqualTo(incidentBefore);
        assertThat(attachmentRow(firstId)).isEqualTo(firstBefore);
        // el primer adjunto sigue disponible
        objectStorage.recover();
        MvcResult firstDownload = download(user, firstId);
        assertThat(firstDownload.getResponse().getStatus()).isEqualTo(200);
        assertThat(firstDownload.getResponse().getContentAsByteArray()).isEqualTo(firstBytes);
    }

    @Test
    void upload_retryAfterRecovery_createsExactlyOneNewAttachment() throws Exception {
        // given: el segundo fichero fallo porque el almacen no respondia
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        long firstId = uploadAndGetId(user, incidentId, jpeg("primero"));
        Map<String, Object> incidentBefore = incidentRow(incidentId);
        Map<String, Object> firstBefore = attachmentRow(firstId);
        byte[] secondBytes = jpeg("segundo");
        objectStorage.failOn(Operation.STORE);
        assertStorageUnavailable(upload(user, incidentId, secondBytes));
        assertThat(countRows(incidentId)).isEqualTo(1);

        // when: el almacen vuelve y se repite solo ese fichero
        objectStorage.recover();
        long secondId = uploadAndGetId(user, incidentId, secondBytes);

        // then: un unico adjunto nuevo, y la incidencia y el primero no cambian
        String list = list(user, incidentId).getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(list, "$.items[*].id");
        assertThat(ids.stream().map(Number::longValue)).containsExactlyInAnyOrder(firstId, secondId);
        assertThat(countRows(incidentId)).isEqualTo(2);
        assertThat(incidentRow(incidentId)).isEqualTo(incidentBefore);
        assertThat(attachmentRow(firstId)).isEqualTo(firstBefore);
        assertThat(sha256In(list, secondId)).isEqualTo(sha256Hex(secondBytes));
    }

    @Test
    void download_whenObjectStoreLoadFails_returns503NotEmpty200() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        byte[] bytes = jpeg("en el almacen de objetos");
        long attachmentId = uploadAndGetId(user, incidentId, bytes);
        objectStorage.failOn(Operation.LOAD);

        // when
        MvcResult result = download(user, attachmentId);

        // then: 503 con ProblemDetail, nunca un 200 vacio ni un 500
        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(result.getResponse().getContentType()).contains("problem+json");
        String body = result.getResponse().getContentAsString();
        assertThat(body).isNotEmpty();
        assertThat(JsonPath.<String>read(body, "$.code")).isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
        assertThat(JsonPath.<String>read(body, "$.requestId")).isNotBlank();

        // y cuando el almacen vuelve, el mismo adjunto se descarga
        objectStorage.recover();
        assertThat(download(user, attachmentId).getResponse().getContentAsByteArray()).isEqualTo(bytes);
    }

    @Test
    void upload_withActiveObject_whenTransactionRollsBack_deletesFromObjectStore() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        int rowsBefore = countRows(incidentId);
        int objectsBefore = objectStorage.objectCount();
        int deletesBefore = objectStorage.calls(Operation.DELETE);
        int filesBefore = filesInStorage();

        // when
        // El rollback se fuerza desde una transaccion externa: si fallara el propio guardado, el fichero
        // se borraria por la excepcion y la prueba no demostraria nada sobre el borrado tras el rollback.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            attachmentService.upload(incidentId, "image/jpeg", new ByteArrayInputStream(jpeg("deshecho")));
            // control: dentro de la transaccion el objeto ya esta escrito, y en el almacen de objetos, no en el disco
            assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore + 1);
            status.setRollbackOnly();
        });

        // then: el doble queda sin el objeto, con una llamada de borrado, y el disco no se ha tocado
        assertThat(objectStorage.objectCount()).isEqualTo(objectsBefore);
        assertThat(objectStorage.calls(Operation.DELETE)).isEqualTo(deletesBefore + 1);
        assertThat(countRows(incidentId)).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    private static void assertStorageUnavailable(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(result.getResponse().getContentType()).contains("problem+json");
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.code")).isEqualTo("ATTACHMENT_STORAGE_UNAVAILABLE");
        assertThat(JsonPath.<String>read(body, "$.requestId")).isNotBlank();
    }

    private long insertLegacyLocalAttachment(long incidentId, long uploaderId, byte[] bytes) throws IOException {
        String storageKey = UUID.randomUUID().toString();
        Path file = storageRoot().resolve(storageKey);
        Files.write(file, bytes);
        legacyFiles.add(file);
        return jdbc.queryForObject("""
                insert into attachments (incident_id, uploader_id, storage_key, content_type, size_bytes, sha256,
                                         created_at, storage_location)
                values (?, ?, ?, 'image/jpeg', ?, ?, ?, 'LOCAL') returning id
                """, Long.class, incidentId, uploaderId, storageKey, bytes.length, sha256Hex(bytes),
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
    }

    private long createIncidentFor(long userId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private MvcResult upload(long userId, long incidentId, byte[] bytes) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(multipart(UPLOAD_URL, incidentId)
                .file(new MockMultipartFile("file", "foto.jpg", "image/jpeg", bytes))).andReturn();
    }

    private long uploadAndGetId(long userId, long incidentId, byte[] bytes) throws Exception {
        MvcResult result = upload(userId, incidentId, bytes);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.id").longValue();
    }

    private MvcResult list(long userId, long incidentId) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get(UPLOAD_URL, incidentId)).andReturn();
    }

    private MvcResult download(long userId, long attachmentId) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(get(CONTENT_URL, attachmentId)).andReturn();
    }

    private static String sha256In(String listJson, long attachmentId) {
        List<String> found = JsonPath.read(listJson, "$.items[?(@.id == " + attachmentId + ")].sha256");
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private String locationOf(long attachmentId) {
        return jdbc.queryForObject("select storage_location from attachments where id = ?", String.class, attachmentId);
    }

    private String storageKeyOf(long attachmentId) {
        return jdbc.queryForObject("select storage_key from attachments where id = ?", String.class, attachmentId);
    }

    private Map<String, Object> incidentRow(long incidentId) {
        return jdbc.queryForMap("select * from incidents where id = ?", incidentId);
    }

    private Map<String, Object> attachmentRow(long attachmentId) {
        return jdbc.queryForMap("select * from attachments where id = ?", attachmentId);
    }

    private int countRows(long incidentId) {
        return jdbc.queryForObject("select count(*) from attachments where incident_id = ?", Integer.class, incidentId);
    }

    private Path storageRoot() {
        return configuredStorageRoot.toAbsolutePath().normalize();
    }

    private int filesInStorage() throws IOException {
        try (Stream<Path> entries = Files.list(storageRoot())) {
            return (int) entries.filter(Files::isRegularFile).count();
        }
    }

    private static long nextUser() {
        return NEXT_USER.getAndIncrement();
    }

    private static byte[] jpeg(String content) {
        byte[] header = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = Arrays.copyOf(header, header.length + data.length);
        System.arraycopy(data, 0, bytes, header.length, data.length);
        return bytes;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
