package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.storage.InMemoryObjectAttachmentStorage;
import com.urbanpulse.backend.incidents.storage.StoredContent;
import com.zaxxer.hikari.HikariDataSource;
import java.io.InputStream;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * Mientras una peticion habla con el almacen de adjuntos no retiene ninguna conexion de la base de datos (spec
 * incidents/019, criterio 9): asi un almacen que no responde no deja sin conexiones al resto de la aplicacion.
 */
@SpringBootTest(properties = "urbanpulse.storage.active-location=OBJECT")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AttachmentConnectionUsageIntegrationTest.PausableStorageConfiguration.class})
class AttachmentConnectionUsageIntegrationTest {

    private static final long USER = 9100L;
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};

    @TestConfiguration(proxyBeanMethods = false)
    static class PausableStorageConfiguration {

        @Bean
        PausableStorage pausableStorage() {
            return new PausableStorage();
        }
    }

    /** El doble de siempre, que ademas se puede detener dentro de una llamada. */
    static class PausableStorage extends InMemoryObjectAttachmentStorage {

        private volatile CountDownLatch entered = new CountDownLatch(1);
        private volatile CountDownLatch release = new CountDownLatch(0);

        void pause() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(1);
        }

        void resume() {
            release.countDown();
        }

        @Override
        public StoredContent store(String storageKey, InputStream content) {
            waitIfPaused();
            return super.store(storageKey, content);
        }

        @Override
        public Resource load(String storageKey) {
            waitIfPaused();
            return super.load(storageKey);
        }

        private void waitIfPaused() {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private PausableStorage storage;

    @Autowired
    private DataSource dataSource;

    @MockitoBean
    private CurrentUserService currentUserService;

    private long incidentId;

    @BeforeEach
    void createIncident() {
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        incidentId = incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    @AfterEach
    void resumeStorage() {
        storage.resume();
    }

    @Test
    void keyedUpload_whileStorageIsWriting_holdsNoConnection() throws Exception {
        assertHoldsNoConnection(upload().header("Idempotency-Key", UUID.randomUUID().toString()), 201);
    }

    @Test
    @Tag("regression")
    void keylessUpload_whileStorageIsWriting_holdsNoConnection() throws Exception {
        assertHoldsNoConnection(upload(), 201);
    }

    @Test
    @Tag("regression")
    void download_whileStorageIsReading_holdsNoConnection() throws Exception {
        String created = mvc.perform(upload()).andReturn().getResponse().getContentAsString();
        long attachmentId = JsonPath.<Number>read(created, "$.id").longValue();

        assertHoldsNoConnection(get("/api/v1/attachments/{id}/content", attachmentId), 200);
    }

    private MockMultipartHttpServletRequestBuilder upload() {
        return multipart("/api/v1/incidents/{id}/attachments", incidentId)
                .file(new MockMultipartFile("file", "foto.jpg", "image/jpeg", JPEG));
    }

    private void assertHoldsNoConnection(RequestBuilder request, int expectedStatus) throws Exception {
        // given: la peticion esta detenida dentro del almacen
        storage.pause();
        CompletableFuture<Integer> response = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(request).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(storage.entered.await(10, TimeUnit.SECONDS)).isTrue();

        // when / then: con espera, porque alguna tarea de fondo puede usar una conexion un instante
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        await().atMost(Duration.ofSeconds(3))
                .untilAsserted(() -> assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero());

        storage.resume();
        assertThat(response.get(10, TimeUnit.SECONDS)).isEqualTo(expectedStatus);
    }
}
