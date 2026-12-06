package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage.Operation;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Subida fiable de adjuntos de punta a punta (spec incidents/016): PostgreSQL real, HTTP real con MockMvc y el
 * proveedor simulado (OBJECT) como almacen activo. Contexto propio, con su directorio de almacenamiento aislado.
 */
@SpringBootTest(properties = {
        "urbanpulse.storage.active-location=OBJECT",
        "urbanpulse.storage.path=target/test-attachments-016"})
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

    private long createIncidentFor(long userId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    // Inserta la fila por JDBC en el estado pedido y deja su objeto en el almacen. Las filas con reserva llevan
    // clave, huella recibida y plazos, como exige el check de la tabla.
    private long insertRow(long incidentId, long uploaderId, AttachmentStatus status, byte[] bytes) {
        String storageKey = UUID.randomUUID().toString();
        StoredContent stored = objectStorage.store(storageKey, new ByteArrayInputStream(bytes));
        boolean reserved = status != AttachmentStatus.AVAILABLE;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return jdbc.queryForObject("""
                insert into attachments (incident_id, uploader_id, storage_key, storage_location, content_type,
                                         size_bytes, sha256, created_at, status, idempotency_key, received_sha256,
                                         attempted_at, expires_at)
                values (?, ?, ?, 'OBJECT', 'image/jpeg', ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, Long.class, incidentId, uploaderId, storageKey, stored.sizeBytes(), stored.sha256(),
                now.minusMinutes(1), status.name(), reserved ? UUID.randomUUID() : null,
                reserved ? stored.sha256() : null, reserved ? now.minusMinutes(1) : null,
                reserved ? now.plusHours(24) : null);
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
