package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Lo que ve cada ciudadano antes y después de unir y separar, con la secuencia de DD-004 §7.3, contra un PostgreSQL
 * real (spec incidents/018, criterios 9 a 11): lo suyo y lo del personal, nunca lo de otro reporte.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CitizenReportAccessIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(8_100_000);
    private final long operator = NEXT_USER.incrementAndGet();
    private final long ana = NEXT_USER.incrementAndGet();
    private final long luis = NEXT_USER.incrementAndGet();

    @MockitoBean
    private CurrentUserService currentUserService;

    @Autowired
    private IncidentService service;

    @Autowired
    private CommentService comments;

    @Autowired
    private AttachmentService attachments;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void mergeAndSplit_eachCitizenSeesOwnAndStaffContributionsNeverTheOtherReporters() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        long anaComment = comment(ana, Role.CITIZEN, a);
        long anaPhoto = photo(ana, Role.CITIZEN, a);
        long luisComment = comment(luis, Role.CITIZEN, b);
        long luisPhoto = photo(luis, Role.CITIZEN, b);
        long staffComment = comment(operator, Role.OPERATOR, a);
        long staffPhoto = photo(operator, Role.OPERATOR, a);

        as(operator, Role.OPERATOR);
        service.merge(a, b, "misma farola", UUID.randomUUID());

        assertSees(ana, a, List.of(staffComment, anaComment), List.of(staffPhoto, anaPhoto));
        assertSees(luis, b, List.of(staffComment, luisComment), List.of(staffPhoto, luisPhoto));
        assertHidden(ana, b, luisPhoto);

        // El detalle: su id y su texto, con el UUID, el estado y la prioridad de la incidencia vigente (criterio 11);
        // el recuento de reportes es solo del personal (criterio 14)
        jdbc.update("update incidents set status = 'IN_PROGRESS', priority = 'HIGH' where id = ?", a);
        jdbc.update("update reports set title = 'La de Luis' where id = ?", b);
        as(luis, Role.CITIZEN);
        IncidentResponse luisDetail = service.findForCurrentUser(b);
        assertThat(luisDetail.id()).isEqualTo(b);
        assertThat(luisDetail.title()).isEqualTo("La de Luis");
        assertThat(luisDetail.reporterId()).isEqualTo(luis);
        assertThat(luisDetail.uuid()).isEqualTo(service.uuidOf(a));
        assertThat(luisDetail.status()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(luisDetail.priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(luisDetail.reportCount()).isNull();
        as(operator, Role.OPERATOR);
        assertThat(service.findForCurrentUser(a).reportCount()).isEqualTo(2);
        assertHidden(luis, a, anaPhoto);

        // Lo que Luis aporta después de la unión va a la incidencia vigente y sigue siendo solo suyo
        long laterComment = comment(luis, Role.CITIZEN, b);
        assertThat(jdbc.queryForObject("select incident_id from comments where id = ?", Long.class, laterComment))
                .isEqualTo(a);
        assertSees(ana, a, List.of(staffComment, anaComment), List.of(staffPhoto, anaPhoto));

        as(operator, Role.OPERATOR);
        long c = service.split(a, b, "no era la misma", UUID.randomUUID()).newIncidentId();

        assertSees(ana, a, List.of(staffComment, anaComment), List.of(staffPhoto, anaPhoto));
        // Lo del personal se queda en la de origen (decisión de la spec)
        assertSees(luis, b, List.of(laterComment, luisComment), List.of(luisPhoto));
        assertHidden(ana, b, luisPhoto);
        assertHidden(luis, a, anaPhoto);
        assertHidden(luis, a, staffPhoto);
        as(luis, Role.CITIZEN);
        assertThat(service.findForCurrentUser(b).uuid()).isEqualTo(service.uuidOf(c));
    }

    @Test
    void merge_sameUploaderAndKeyInBothIncidents_keepsBothPhotosAndReplaysDoNotDuplicate() {
        long a = reportedBy(ana);
        long b = reportedBy(ana);
        UUID key = UUID.randomUUID();
        as(ana, Role.CITIZEN);
        long inA = attachments.upload(a, "image/jpeg", jpeg(), key).attachment().id();
        long inB = attachments.upload(b, "image/jpeg", jpeg(), key).attachment().id();

        as(operator, Role.OPERATOR);
        service.merge(a, b, "la mandó dos veces", UUID.randomUUID());

        as(ana, Role.CITIZEN);
        assertThat(attachments.findForIncident(a, 100, null).items()).extracting(AttachmentResponse::id)
                .containsExactly(inA);
        assertThat(attachments.findForIncident(b, 100, null).items()).extracting(AttachmentResponse::id)
                .containsExactly(inB);
        // Repetir la subida por el reporte de A, ya unida, devuelve la misma foto
        assertThat(attachments.upload(a, "image/jpeg", jpeg(), key).attachment().id()).isEqualTo(inA);
        assertThat(jdbc.queryForObject("select count(*) from attachments where uploader_id = ?", Integer.class, ana))
                .isEqualTo(2);
    }

    @Test
    void upload_replayedAfterMerge_returnsTheSameAttachment() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        UUID key = UUID.randomUUID();
        as(luis, Role.CITIZEN);
        long first = attachments.upload(b, "image/jpeg", jpeg(), key).attachment().id();

        as(operator, Role.OPERATOR);
        service.merge(a, b, "x", UUID.randomUUID());

        as(luis, Role.CITIZEN);
        assertThat(attachments.upload(b, "image/jpeg", jpeg(), key).attachment().id()).isEqualTo(first);
        assertThat(attachments.findUpload(b, key).attachment().id()).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from attachments where uploader_id = ?", Integer.class, luis))
                .isEqualTo(1);
    }

    @Test
    void comment_whileItsIncidentIsBeingMerged_waitsAndEndsInTheSurvivor() throws Exception {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        CountDownLatch merged = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            as(operator, Role.OPERATOR);
            Future<?> merge = pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                service.merge(a, b, "x", UUID.randomUUID());
                merged.countDown();
                await(release);
                return null;
            }));
            await(merged);

            as(luis, Role.CITIZEN);
            Future<Long> comment = pool.submit(() -> comments.add(b, new AddCommentCommand("mientras")).id());
            Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and wait_event_type = 'Lock'
                      and query ilike '%from reports%for share%'""", Integer.class) > 0);
            release.countDown();

            merge.get(20, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("select incident_id from comments where id = ?", Long.class,
                    comment.get(20, TimeUnit.SECONDS))).isEqualTo(a);
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertSees(long citizen, long reportId, List<Long> commentIds, List<Long> photoIds) {
        as(citizen, Role.CITIZEN);
        assertThat(comments.findForIncident(reportId, 100, null).items()).extracting(CommentResponse::id)
                .containsExactlyElementsOf(commentIds);
        assertThat(attachments.findForIncident(reportId, 100, null).items()).extracting(AttachmentResponse::id)
                .containsExactlyElementsOf(photoIds);
        photoIds.forEach(id -> assertThat(attachments.loadContent(id)).isNotNull());
    }

    // Ni la foto del otro, ni su reporte, ni subir o comentar en él
    private void assertHidden(long citizen, long otherReportId, long otherPhoto) {
        as(citizen, Role.CITIZEN);
        assertThatThrownBy(() -> attachments.loadContent(otherPhoto)).isInstanceOf(AttachmentNotFoundException.class);
        if (jdbc.queryForObject("select count(*) from reports where id = ? and reporter_id = ?", Integer.class,
                otherReportId, citizen) > 0) {
            return;
        }
        assertThatThrownBy(() -> service.findForCurrentUser(otherReportId))
                .isInstanceOf(IncidentNotFoundException.class);
        assertThatThrownBy(() -> attachments.findForIncident(otherReportId, 100, null))
                .isInstanceOf(IncidentNotFoundException.class);
        assertThatThrownBy(() -> comments.findForIncident(otherReportId, 100, null))
                .isInstanceOf(IncidentNotFoundException.class);
        assertThatThrownBy(() -> comments.add(otherReportId, new AddCommentCommand("intruso")))
                .isInstanceOf(IncidentNotFoundException.class);
        assertThatThrownBy(() -> attachments.upload(otherReportId, "image/jpeg", jpeg()))
                .isInstanceOf(IncidentNotFoundException.class);
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private long reportedBy(long citizen) {
        as(citizen, Role.CITIZEN);
        return service.create(new ReportIncidentCommand("Farola apagada", null, null, 36.7, -4.4,
                LocationSource.MAP, null)).id();
    }

    private long comment(long user, Role role, long incidentId) {
        as(user, role);
        return comments.add(incidentId, new AddCommentCommand("de " + user)).id();
    }

    private long photo(long user, Role role, long incidentId) {
        as(user, role);
        return attachments.upload(incidentId, "image/jpeg", jpeg()).id();
    }

    private static ByteArrayInputStream jpeg() {
        byte[] bytes = new byte[64];
        System.arraycopy(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 0, bytes, 0, 4);
        return new ByteArrayInputStream(bytes);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Tiempo agotado esperando al otro hilo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
