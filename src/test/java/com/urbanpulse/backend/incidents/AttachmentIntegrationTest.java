package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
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
 * Subida, listado y descarga de adjuntos de punta a punta contra PostgreSQL real y el disco (spec incidents/005).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AttachmentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(5000);
    private static final String UPLOAD_URL = "/api/v1/incidents/{id}/attachments";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private AttachmentService attachmentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private TechnicianIncidentAccess technicianAccess;

    @Value("${urbanpulse.storage.path}")
    private Path configuredStorageRoot;

    @ParameterizedTest(name = "{0}")
    @MethodSource("allowedFiles")
    void upload_validJpegPngMp4_returns201AndStoresFileWithUuidName(String contentType, byte[] bytes)
            throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);

        // when
        MvcResult result = upload(user, incidentId, new MockMultipartFile("file", "foto", contentType, bytes));

        // then
        String body = result.getResponse().getContentAsString();
        long attachmentId = JsonPath.<Number>read(body, "$.id").longValue();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Location"))
                .endsWith("/api/v1/attachments/" + attachmentId + "/content");
        assertThat(JsonPath.<String>read(body, "$.contentType")).isEqualTo(contentType);
        assertThat(JsonPath.<Number>read(body, "$.sizeBytes").longValue()).isEqualTo(bytes.length);
        assertThat(JsonPath.<String>read(body, "$.sha256")).isEqualTo(sha256Hex(bytes));
        String storageKey = jdbc.queryForObject(
                "select storage_key from attachments where id = ?", String.class, attachmentId);
        assertThat(UUID.fromString(storageKey)).hasToString(storageKey);
        assertThat(Files.readAllBytes(storageRoot().resolve(storageKey))).isEqualTo(bytes);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedFiles")
    void upload_notAllowedFakeHeaderOrEmpty_returns422AndStoresNothing(
            String contentType, byte[] bytes) throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MvcResult result = upload(user, incidentId, new MockMultipartFile("file", "x", contentType, bytes));

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(result.getResolvedException()).isInstanceOf(AttachmentTypeNotAllowedException.class);
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @Test
    void upload_withMaliciousFilename_storesUuidInsideStorageOnly() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        Path root = storageRoot();
        MockMultipartFile file = new MockMultipartFile("file", "../../etc/passwd", "image/jpeg", jpeg());

        // when
        MvcResult result = upload(user, incidentId, file);

        // then
        long attachmentId = JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.id").longValue();
        String storageKey = jdbc.queryForObject(
                "select storage_key from attachments where id = ?", String.class, attachmentId);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(UUID.fromString(storageKey)).hasToString(storageKey);
        assertThat(root.resolve(storageKey)).exists().hasParent(root);
        assertThat(root.getParent().resolve("passwd")).doesNotExist();
        assertThat(root.getParent().resolve("etc/passwd")).doesNotExist();
        assertThat(root.getParent().getParent().resolve("passwd")).doesNotExist();
        assertThat(root.getParent().getParent().resolve("etc/passwd")).doesNotExist();
        assertThat(root.resolve("passwd")).doesNotExist();
    }

    @Test
    void uploadAndList_onOthersOrMissingIncident_return404IncidentNotFound() throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long incidentId = createIncidentFor(owner);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg());
        MvcResult uploadOthers = upload(other, incidentId, file);
        MvcResult listOthers = list(other, incidentId, null, null);
        MvcResult uploadMissing = upload(other, Long.MAX_VALUE, file);
        MvcResult listMissing = list(other, Long.MAX_VALUE, null, null);

        // then: ajena e inexistente son indistinguibles (misma excepcion, code y mensaje con el id pedido)
        assertIncidentNotFound(uploadOthers, incidentId);
        assertIncidentNotFound(listOthers, incidentId);
        assertIncidentNotFound(uploadMissing, Long.MAX_VALUE);
        assertIncidentNotFound(listMissing, Long.MAX_VALUE);
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @Test
    void list_withThreeAttachments_pagesNewestFirst() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        long first = uploadJpegAndGetId(user, incidentId);
        long second = uploadJpegAndGetId(user, incidentId);
        long third = uploadJpegAndGetId(user, incidentId);

        // when
        String page1 = list(user, incidentId, 2, null).getResponse().getContentAsString();
        String pageToken = JsonPath.read(page1, "$.nextPageToken");
        String page2 = list(user, incidentId, 2, pageToken).getResponse().getContentAsString();

        // then
        assertThat(idsOf(page1)).containsExactly(third, second);
        assertThat(pageToken).isNotNull();
        assertThat(idsOf(page2)).containsExactly(first);
        assertThat(JsonPath.<Object>read(page2, "$.nextPageToken")).isNull();
    }

    @Test
    void paginacion_list_withTiedCreatedAt_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: spec shared/003, criterio 2. Tres adjuntos con la misma fecha (fijada por SQL) y uno anterior
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        long oldest = uploadJpegAndGetId(user, incidentId);
        long tiedA = uploadJpegAndGetId(user, incidentId);
        long tiedB = uploadJpegAndGetId(user, incidentId);
        long tiedC = uploadJpegAndGetId(user, incidentId);
        jdbc.update("update attachments set created_at = timestamptz '2026-01-01 10:00:00+00' where id in (?, ?, ?)",
                tiedA, tiedB, tiedC);
        jdbc.update("update attachments set created_at = timestamptz '2026-01-01 09:00:00+00' where id = ?", oldest);

        // when: se recorren todas las páginas de una en una
        List<Long> walked = new ArrayList<>();
        String pageToken = null;
        String page;
        do {
            page = list(user, incidentId, 1, pageToken).getResponse().getContentAsString();
            walked.addAll(idsOf(page));
            pageToken = JsonPath.read(page, "$.nextPageToken");
        } while (pageToken != null && walked.size() <= 4);

        // then: el empate se desempata por id descendente, sin repetir ni perder ninguno, y la última página es nula
        assertThat(walked).containsExactly(tiedC, tiedB, tiedA, oldest);
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void download_ownAttachment_returnsSameBytesAndHeaders() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        byte[] bytes = jpeg();
        long attachmentId = uploadJpegAndGetId(user, incidentId);
        when(currentUserService.currentUserId()).thenReturn(user);

        // when
        MvcResult full = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();
        MvcResult partial = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)
                .header("Range", "bytes=0-3")).andReturn();

        // then
        assertThat(full.getResponse().getStatus()).isEqualTo(200);
        assertThat(full.getResponse().getContentAsByteArray()).isEqualTo(bytes);
        assertThat(full.getResponse().getContentType()).isEqualTo("image/jpeg");
        assertThat(full.getResponse().getHeader("Content-Length")).isEqualTo(String.valueOf(bytes.length));
        assertThat(full.getResponse().getHeader("Content-Disposition"))
                .isEqualTo("inline; filename=\"attachment-" + attachmentId + ".jpg\"");
        assertThat(full.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(partial.getResponse().getStatus()).isEqualTo(206);
        assertThat(partial.getResponse().getContentAsByteArray()).isEqualTo(Arrays.copyOf(bytes, 4));
    }

    @Test
    void download_othersOrMissingAttachment_return404AttachmentNotFound() throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long attachmentId = uploadJpegAndGetId(owner, createIncidentFor(owner));
        when(currentUserService.currentUserId()).thenReturn(other);

        // when
        MvcResult others = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();
        MvcResult missing = mvc.perform(get("/api/v1/attachments/{id}/content", Long.MAX_VALUE)).andReturn();

        // then
        assertAttachmentNotFound(others, attachmentId);
        assertAttachmentNotFound(missing, Long.MAX_VALUE);
    }

    @Test
    void upload_whenTransactionRollsBack_deletesStoredFile() throws Exception {
        // given
        long user = nextUser();
        long incidentId = createIncidentFor(user);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();
        byte[] bytes = jpeg();

        // when
        // El rollback se fuerza desde una transaccion externa: si fallara el propio guardado, el fichero
        // se borraria por la excepcion y la prueba no demostraria nada sobre el borrado tras el rollback.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            attachmentService.upload(incidentId, "image/jpeg", new ByteArrayInputStream(bytes));
            // control: dentro de la transaccion el fichero ya esta escrito
            try {
                assertThat(filesInStorage()).isEqualTo(filesBefore + 1);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            status.setRollbackOnly();
        });

        // then
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @Test
    void upload_onRejectedOrClosedIncident_returns409AndStoresNothing() throws Exception {
        // given
        long user = nextUser();
        long rejectedId = createIncidentFor(user);
        incidentService.changeStatus(rejectedId, IncidentStatus.REJECTED);
        long closedId = createIncidentFor(user);
        for (IncidentStatus target : List.of(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, IncidentStatus.CLOSED)) {
            incidentService.changeStatus(closedId, target);
        }
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg());
        MvcResult onRejected = upload(user, rejectedId, file);
        MvcResult onClosed = upload(user, closedId, file);

        // then
        for (MvcResult result : List.of(onRejected, onClosed)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(result.getResolvedException()).isInstanceOf(IncidentNotAcceptingAttachmentsException.class);
        }
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN"})
    void upload_asOperatorOrTechnicianOnOthersIncident_returns201WithStaffAsUploader(Role role) throws Exception {
        // given
        long owner = nextUser();
        long staff = nextUser();
        long incidentId = createIncidentFor(owner);
        as(staff, role);

        // when
        MvcResult result = upload(staff, incidentId, new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg()));

        // then
        String body = result.getResponse().getContentAsString();
        long attachmentId = JsonPath.<Number>read(body, "$.id").longValue();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<Number>read(body, "$.uploaderId").longValue()).isEqualTo(staff);
        assertThat(jdbc.queryForObject("select uploader_id from attachments where id = ?", Long.class, attachmentId))
                .isEqualTo(staff);
    }

    @Test
    void upload_byReporterStoresReportId_byStaffLeavesItNull() throws Exception {
        // given: lo que aporta el ciudadano va a su reporte, con y sin clave; lo del personal no (spec 018)
        long owner = nextUser();
        long operator = nextUser();
        long incidentId = createIncidentFor(owner);
        long ownerPhoto = uploadJpegAndGetId(owner, incidentId);
        MvcResult withKey = mvc.perform(multipart(UPLOAD_URL, incidentId)
                .file(new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg()))
                .header("Idempotency-Key", UUID.randomUUID().toString())).andReturn();
        long ownerPhotoWithKey = JsonPath.<Number>read(withKey.getResponse().getContentAsString(), "$.id").longValue();
        as(operator, Role.OPERATOR);

        // when
        long operatorPhoto = uploadJpegAndGetId(operator, incidentId);

        // then
        assertThat(reportIdOf(ownerPhoto)).isEqualTo(incidentId);
        assertThat(reportIdOf(ownerPhotoWithKey)).isEqualTo(incidentId);
        assertThat(reportIdOf(operatorPhoto)).isNull();
    }

    private Long reportIdOf(long attachmentId) {
        return jdbc.queryForObject("select report_id from attachments where id = ?", Long.class, attachmentId);
    }

    @Test
    void upload_asAdminOnOthersIncident_returns403AndStoresNothing() throws Exception {
        // given
        long owner = nextUser();
        long admin = nextUser();
        long incidentId = createIncidentFor(owner);
        as(admin, Role.ADMIN);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MvcResult result = upload(admin, incidentId, new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg()));

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResolvedException()).isInstanceOf(ForbiddenException.class);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN"})
    void listAndDownload_asStaffOnOthersIncident_return200(Role role) throws Exception {
        // given
        long owner = nextUser();
        long staff = nextUser();
        long incidentId = createIncidentFor(owner);
        long attachmentId = uploadJpegAndGetId(owner, incidentId);
        as(staff, role);

        // when
        MvcResult list = list(staff, incidentId, null, null);
        MvcResult download = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();

        // then
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsOf(list.getResponse().getContentAsString())).contains(attachmentId);
        assertThat(download.getResponse().getStatus()).isEqualTo(200);
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(jpeg());
    }

    @Test
    void upload_asStaffOnRejectedOrClosedIncident_returns409() throws Exception {
        // given
        long owner = nextUser();
        long staff = nextUser();
        long rejectedId = createIncidentFor(owner);
        incidentService.changeStatus(rejectedId, IncidentStatus.REJECTED);
        long closedId = createIncidentFor(owner);
        for (IncidentStatus target : List.of(IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED,
                IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, IncidentStatus.CLOSED)) {
            incidentService.changeStatus(closedId, target);
        }
        as(staff, Role.OPERATOR);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg());
        MvcResult onRejected = upload(staff, rejectedId, file);
        MvcResult onClosed = upload(staff, closedId, file);

        // then
        for (MvcResult result : List.of(onRejected, onClosed)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(result.getResolvedException()).isInstanceOf(IncidentNotAcceptingAttachmentsException.class);
        }
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @Test
    void uploadListAndDownload_asTechnicianOutOfScope_return404LikeMissingAndStoreNothing(CapturedOutput output)
            throws Exception {
        // given: la incidencia no está en su ámbito (spec incidents/011, criterios 1 y 2)
        long owner = nextUser();
        long technician = nextUser();
        long incidentId = createIncidentFor(owner);
        long attachmentId = uploadJpegAndGetId(owner, incidentId);
        as(technician, Role.TECHNICIAN);
        when(technicianAccess.canSee(technician, incidentId)).thenReturn(false);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();

        // when
        MvcResult upload = upload(technician, incidentId,
                new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg()));
        MvcResult list = list(technician, incidentId, null, null);
        MvcResult download = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();

        // then: igual que una incidencia o un adjunto inexistentes, sin filas ni ficheros nuevos
        assertIncidentNotFound(upload, incidentId);
        assertIncidentNotFound(list, incidentId);
        assertAttachmentNotFound(download, attachmentId);
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
        assertThat(output.getAll())
                .contains("Acceso denegado a la incidencia " + incidentId + " para el usuario " + technician);
    }

    @Test
    void upload_asTechnicianWhoSeesButCannotContribute_returns403AndStoresNothing() throws Exception {
        // given: la ve, pero no la empezó ni es el designado (spec incidents/011, criterio 6)
        long owner = nextUser();
        long technician = nextUser();
        long incidentId = createIncidentFor(owner);
        as(technician, Role.TECHNICIAN);
        when(technicianAccess.canContribute(technician, incidentId)).thenReturn(false);
        int rowsBefore = countRows();
        int filesBefore = filesInStorage();
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg());

        // when: sin clave y con clave de idempotencia (la reserva tampoco se crea)
        MvcResult withoutKey = upload(technician, incidentId, file);
        MvcResult withKey = mvc.perform(multipart(UPLOAD_URL, incidentId).file(file)
                .header("Idempotency-Key", UUID.randomUUID().toString())).andReturn();

        // then
        for (MvcResult result : List.of(withoutKey, withKey)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(403);
            assertThat(result.getResolvedException()).isInstanceOf(ForbiddenException.class);
            assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("FORBIDDEN");
        }
        assertThat(countRows()).isEqualTo(rowsBefore);
        assertThat(filesInStorage()).isEqualTo(filesBefore);
    }

    @Test
    void download_asCitizenOnOthersAttachment_returns404LikeMissing(CapturedOutput output) throws Exception {
        // given
        long owner = nextUser();
        long other = nextUser();
        long incidentId = createIncidentFor(owner);
        long attachmentId = uploadJpegAndGetId(owner, incidentId);
        as(other, Role.CITIZEN);

        // when
        MvcResult others = mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId)).andReturn();
        MvcResult missing = mvc.perform(get("/api/v1/attachments/{id}/content", Long.MAX_VALUE)).andReturn();

        // then
        assertAttachmentNotFound(others, attachmentId);
        assertAttachmentNotFound(missing, Long.MAX_VALUE);
        // el acceso denegado lo registra la regla común, con el id de la incidencia (spec 005, criterio 10)
        assertThat(output.getAll())
                .contains("Acceso denegado a la incidencia " + incidentId + " para el usuario " + other);
    }

    @Test
    void endpoints_withoutSession_return401() throws Exception {
        // given
        long owner = nextUser();
        long incidentId = createIncidentFor(owner);
        long attachmentId = uploadJpegAndGetId(owner, incidentId);
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());
        when(currentUserService.currentUserRoles()).thenThrow(new UnauthenticatedException());

        // when / then
        MockMultipartFile file = new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg());
        mvc.perform(multipart(UPLOAD_URL, incidentId).file(file))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(UPLOAD_URL, incidentId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/attachments/{id}/content", attachmentId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // un adjunto inexistente tambien da 401, no 404: no se revela si existe
        mvc.perform(get("/api/v1/attachments/{id}/content", Long.MAX_VALUE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private static Stream<Arguments> allowedFiles() {
        return Stream.of(
                Arguments.of("image/jpeg", jpeg()),
                Arguments.of("image/png", png()),
                Arguments.of("video/mp4", mp4("isom")),
                Arguments.of("video/mp4", mp4("mp42")));
    }

    private static Stream<Arguments> rejectedFiles() {
        return Stream.of(
                Arguments.of("application/pdf", "%PDF-1.7 contenido".getBytes(StandardCharsets.US_ASCII)),
                Arguments.of("image/jpeg", "esto no es una imagen".getBytes(StandardCharsets.UTF_8)),
                Arguments.of("image/jpeg", new byte[0]),
                // ISO-BMFF que no es video MP4, declarado como video/mp4 (marca principal fuera de la lista)
                Arguments.of("video/mp4", mp4("heic")),
                Arguments.of("video/mp4", mp4("qt  ")),
                Arguments.of("video/mp4", mp4("M4A ")));
    }

    private static byte[] jpeg() {
        return withHeader(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
    }

    private static byte[] png() {
        return withHeader(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
    }

    private static byte[] mp4(String majorBrand) {
        byte[] header = {0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 0, 0, 0, 0};
        System.arraycopy(majorBrand.getBytes(StandardCharsets.US_ASCII), 0, header, 8, 4);
        return withHeader(header);
    }

    private static byte[] withHeader(byte[] header) {
        byte[] data = "datos de prueba".getBytes(StandardCharsets.US_ASCII);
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

    private static long nextUser() {
        return NEXT_USER.getAndIncrement();
    }

    private long createIncidentFor(long userId) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return incidentService.create(new ReportIncidentCommand(
                "Incidencia", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        // El técnico, con la incidencia en su ámbito y permiso para aportar (spec 011); los casos fuera de ámbito lo
        // cambian después. Los demás roles no consultan la interfaz.
        when(technicianAccess.canSee(eq(userId), any())).thenReturn(true);
        when(technicianAccess.canContribute(eq(userId), any())).thenReturn(true);
    }

    private MvcResult upload(long userId, long incidentId, MockMultipartFile file) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        return mvc.perform(multipart(UPLOAD_URL, incidentId).file(file)).andReturn();
    }

    private long uploadJpegAndGetId(long userId, long incidentId) throws Exception {
        MvcResult result = upload(userId, incidentId,
                new MockMultipartFile("file", "foto.jpg", "image/jpeg", jpeg()));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.id").longValue();
    }

    private MvcResult list(long userId, long incidentId, Integer pageSize, String pageToken) throws Exception {
        when(currentUserService.currentUserId()).thenReturn(userId);
        var request = get(UPLOAD_URL, incidentId);
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private static List<Long> idsOf(String pageJson) {
        List<Number> ids = JsonPath.read(pageJson, "$.items[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private static void assertIncidentNotFound(MvcResult result, long requestedId) {
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResolvedException()).isInstanceOf(IncidentNotFoundException.class);
        IncidentNotFoundException exception = (IncidentNotFoundException) result.getResolvedException();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe la incidencia " + requestedId);
    }

    private static void assertAttachmentNotFound(MvcResult result, long requestedId) {
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResolvedException()).isInstanceOf(AttachmentNotFoundException.class);
        AttachmentNotFoundException exception = (AttachmentNotFoundException) result.getResolvedException();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe el adjunto " + requestedId);
    }

    private Path storageRoot() {
        return configuredStorageRoot.toAbsolutePath().normalize();
    }

    private int countRows() {
        return jdbc.queryForObject("select count(*) from attachments", Integer.class);
    }

    private int filesInStorage() throws IOException {
        try (Stream<Path> entries = Files.list(storageRoot())) {
            return (int) entries.filter(Files::isRegularFile).count();
        }
    }
}
