package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.domain.ReportRepository;
import com.urbanpulse.backend.incidents.domain.StorageLocation;
import com.urbanpulse.backend.incidents.storage.AttachmentStorage;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import com.urbanpulse.backend.incidents.storage.SeaweedFsContainer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Adjuntos anteriores en disco (LOCAL) y nuevos en el almacen externo (OBJECT), con PostgreSQL y SeaweedFS reales (spec
 * incidents/019, criterios 5, 6 y 7).
 */
@SpringBootTest(properties = {"urbanpulse.storage.active-location=OBJECT",
        "urbanpulse.storage.path=target/test-attachments-019"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class S3AttachmentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(19000);
    private static final String CONTENT_URL = "/api/v1/attachments/{id}/content";

    private static String bucket;

    @DynamicPropertySource
    static void externalStorage(DynamicPropertyRegistry registry) {
        bucket = SeaweedFsContainer.shared().newBucket();
        registry.add("urbanpulse.storage.s3.bucket", () -> bucket);
        registry.add("urbanpulse.storage.s3.endpoint", () -> SeaweedFsContainer.shared().endpoint());
        registry.add("urbanpulse.storage.s3.access-key", () -> SeaweedFsContainer.ACCESS_KEY);
        registry.add("urbanpulse.storage.s3.secret-key", () -> SeaweedFsContainer.SECRET_KEY);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private List<AttachmentStorage> storages;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private AttachmentReservations reservations;

    @Autowired
    private AttachmentQuota quota;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Value("${urbanpulse.storage.path}")
    private Path storagePath;

    private final long owner = NEXT_USER.getAndIncrement();
    private final long other = NEXT_USER.getAndIncrement();
    private final byte[] legacyBytes = jpeg("anterior, en disco");
    private final byte[] newBytes = jpeg("nuevo, en el almacen externo");

    @Test
    void upload_withLegacyLocalAttachment_keepsBothAndEachDownloadsItsBytes() throws Exception {
        long incidentId = incidentOf(owner);
        long legacyId = insertLegacyLocalAttachment(incidentId);

        long newId = upload(incidentId, newBytes);

        // el nuevo, en el almacen externo y no en el disco; el anterior, donde estaba
        assertThat(column("storage_location", newId)).isEqualTo("OBJECT");
        assertThat(column("storage_location", legacyId)).isEqualTo("LOCAL");
        assertThat(storagePath.resolve(column("storage_key", newId))).doesNotExist();
        String list = mvc.perform(get("/api/v1/incidents/{id}/attachments", incidentId)).andReturn()
                .getResponse().getContentAsString();
        assertThat(JsonPath.<List<Integer>>read(list, "$.items[*].id"))
                .containsExactlyInAnyOrder((int) legacyId, (int) newId);
        // cada descarga trae sus bytes, con el sha256 que da el listado
        assertDownloads(legacyId, legacyBytes, list);
        assertDownloads(newId, newBytes, list);
    }

    @Test
    void backToLocal_newOnesGoToDiskAndObjectOnesStillDownload() throws Exception {
        long incidentId = incidentOf(owner);
        long objectId = upload(incidentId, newBytes);

        // LOCAL activo con el almacen externo todavia configurado
        AttachmentService backToLocal = new AttachmentService(incidentService, attachmentRepository,
                new AttachmentStorageSelector(storages, StorageLocation.LOCAL), currentUserService, reservations, quota,
                Clock.systemUTC(), reportRepository, transactionManager);
        long localId = backToLocal.upload(incidentId, "image/jpeg", new ByteArrayInputStream(legacyBytes)).id();

        assertThat(column("storage_location", localId)).isEqualTo("LOCAL");
        assertThat(storagePath.resolve(column("storage_key", localId))).hasBinaryContent(legacyBytes);
        assertThat(backToLocal.loadContent(objectId).content().getContentAsByteArray()).isEqualTo(newBytes);
        assertThat(backToLocal.loadContent(localId).content().getContentAsByteArray()).isEqualTo(legacyBytes);
    }

    @Test
    void download_asOtherCitizen_returns404ForBothLocations() throws Exception {
        long incidentId = incidentOf(owner);
        long legacyId = insertLegacyLocalAttachment(incidentId);
        long newId = upload(incidentId, newBytes);

        long othersIncidentId = incidentOf(other);
        assertNotFound(legacyId);
        assertNotFound(newId);

        // Unir las dos incidencias no da acceso a lo del otro reportante (spec incidents/018)
        as(NEXT_USER.getAndIncrement(), Role.OPERATOR);
        incidentService.merge(incidentId, othersIncidentId, "la misma", UUID.randomUUID());
        assertThat(download(legacyId).getContentAsByteArray()).isEqualTo(legacyBytes);
        assertThat(download(newId).getContentAsByteArray()).isEqualTo(newBytes);

        as(other, Role.CITIZEN);
        assertNotFound(legacyId);
        assertNotFound(newId);
        as(owner, Role.CITIZEN);
        assertThat(download(legacyId).getContentAsByteArray()).isEqualTo(legacyBytes);
        assertThat(download(newId).getContentAsByteArray()).isEqualTo(newBytes);
    }

    @Test
    void download_withRange_returns206ForBothLocations() throws Exception {
        long incidentId = incidentOf(owner);
        assertPartial(insertLegacyLocalAttachment(incidentId), legacyBytes);
        assertPartial(upload(incidentId, newBytes), newBytes);
    }

    @Test
    void directRequestWithoutCredentials_returns403() throws Exception {
        long id = upload(incidentOf(owner), newBytes);
        URI object = URI.create(SeaweedFsContainer.shared().endpoint() + "/" + bucket + "/"
                + column("storage_key", id));

        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(object).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(403);
    }

    private void assertDownloads(long attachmentId, byte[] expected, String list) throws Exception {
        MockHttpServletResponse response = download(attachmentId);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsByteArray()).isEqualTo(expected);
        assertThat(JsonPath.<List<String>>read(list, "$.items[?(@.id == " + attachmentId + ")].sha256"))
                .containsExactly(sha256Hex(expected));
    }

    private void assertNotFound(long attachmentId) throws Exception {
        MockHttpServletResponse response = download(attachmentId);
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(response.getContentAsString(), "$.code")).isEqualTo("ATTACHMENT_NOT_FOUND");
    }

    private void assertPartial(long attachmentId, byte[] full) throws Exception {
        MockHttpServletResponse response = mvc.perform(get(CONTENT_URL, attachmentId)
                .header(HttpHeaders.RANGE, "bytes=2-5")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(206);
        assertThat(response.getHeader(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes 2-5/" + full.length);
        assertThat(response.getContentAsByteArray()).isEqualTo(Arrays.copyOfRange(full, 2, 6));
    }

    private MockHttpServletResponse download(long attachmentId) throws Exception {
        return mvc.perform(get(CONTENT_URL, attachmentId)).andReturn().getResponse();
    }

    private long upload(long incidentId, byte[] bytes) throws Exception {
        MockHttpServletResponse response = mvc.perform(multipart("/api/v1/incidents/{id}/attachments", incidentId)
                .file(new MockMultipartFile("file", "foto.jpg", "image/jpeg", bytes))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return JsonPath.<Number>read(response.getContentAsString(), "$.id").longValue();
    }

    /** Un adjunto de antes de tener almacen externo, del reporte con el que nacio la incidencia. */
    private long insertLegacyLocalAttachment(long incidentId) throws IOException {
        String storageKey = UUID.randomUUID().toString();
        Files.write(storagePath.resolve(storageKey), legacyBytes);
        return jdbc.queryForObject("""
                insert into attachments (incident_id, report_id, uploader_id, storage_key, content_type, size_bytes,
                                         sha256, created_at, storage_location)
                values (?, ?, ?, ?, 'image/jpeg', ?, ?, ?, 'LOCAL') returning id
                """, Long.class, incidentId, incidentId, owner, storageKey, legacyBytes.length, sha256Hex(legacyBytes),
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
    }

    /** Deja al ciudadano como usuario actual. */
    private long incidentOf(long citizen) {
        as(citizen, Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private String column(String name, long attachmentId) {
        return jdbc.queryForObject("select " + name + " from attachments where id = ?", String.class, attachmentId);
    }

    private static byte[] jpeg(String content) {
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = Arrays.copyOf(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 4 + data.length);
        System.arraycopy(data, 0, bytes, 4, data.length);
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
