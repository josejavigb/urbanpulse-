package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.AuditableAction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/** Separación de un reporte contra un PostgreSQL real (spec incidents/018, criterios 9 y 10). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class IncidentSplitIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(7_900_000);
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
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @Test
    void split_movesTheReportAndItsContributionsToANewReportedIncident() {
        // given: A de Ana con el reporte de Luis unido y un comentario del personal, ya validada y con prioridad
        long a = reportedBy(ana, "La de Ana", 36.70);
        long b = reportedBy(luis, "La de Luis", 36.71);
        as(luis, Role.CITIZEN);
        long luisComment = comments.add(b, new AddCommentCommand("de Luis")).id();
        as(ana, Role.CITIZEN);
        long anaComment = comments.add(a, new AddCommentCommand("de Ana")).id();
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());
        long staffComment = comments.add(a, new AddCommentCommand("del personal")).id();
        service.changeStatus(a, IncidentStatus.VALIDATED);
        service.changePriority(a, IncidentPriority.HIGH);
        UUID uuidA = service.uuidOf(a);

        // when
        IncidentSplitResponse result = service.split(a, b, "no es la misma", UUID.randomUUID());

        // then
        long c = result.newIncidentId();
        assertThat(c).isNotIn(a, b);
        assertThat(result.originId()).isEqualTo(a);
        assertThat(result.originUuid()).isEqualTo(uuidA);
        assertThat(result.newUuid()).isNotIn(uuidA, service.uuidOf(b));
        assertThat(result.originReportCount()).isEqualTo(1);

        IncidentResponse created = service.findById(c);
        assertThat(created.uuid()).isEqualTo(result.newUuid());
        assertThat(created.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(created.priority()).isNull();
        assertThat(created.reporterId()).isEqualTo(luis);
        assertThat(created.title()).isEqualTo("La de Luis");
        assertThat(created.latitude()).isEqualTo(36.71);
        assertThat(created.createdAt()).isEqualTo(service.findById(b).createdAt());

        assertThat(reportsIn(c)).containsExactly(b);
        assertThat(reportsIn(a)).containsExactly(a);
        assertThat(commentIncident(luisComment)).isEqualTo(c);
        assertThat(commentIncident(anaComment)).isEqualTo(a);
        assertThat(commentIncident(staffComment)).isEqualTo(a);
        IncidentResponse origin = service.findById(a);
        assertThat(origin.status()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(origin.priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(origin.title()).isEqualTo("La de Ana");

        assertThat(events.stream(IncidentReportSplit.class)).singleElement().satisfies(event -> {
            assertThat(event.originId()).isEqualTo(a);
            assertThat(event.originUuid()).isEqualTo(uuidA);
            assertThat(event.newIncidentId()).isEqualTo(c);
            assertThat(event.newUuid()).isEqualTo(result.newUuid());
            assertThat(event.reportId()).isEqualTo(b);
            assertThat(event.reporterId()).isEqualTo(luis);
            assertThat(event.actorId()).isEqualTo(operator);
        });
        assertThat(splitAudits()).singleElement().satisfies(audit -> {
            assertThat(audit.resourceId()).isEqualTo(a);
            assertThat(audit.incidentUuid()).isEqualTo(uuidA);
            assertThat(audit.relatedIncidentUuid()).isEqualTo(result.newUuid());
            assertThat(audit.detail()).isNull();
        });
    }

    /** Deuda D-F7: reporterId de la incidencia sigue siendo el de Ana, y no dice que Luis también la reportó. */
    @Test
    @Tag("regression")
    void split_theOriginalReport_keepsTheRemainingCitizenCommentsAsFromAReporter() {
        long a = reportedBy(ana, "La de Ana", 36.70);
        long b = reportedBy(luis, "La de Luis", 36.71);
        as(luis, Role.CITIZEN);
        assertThat(comments.add(b, new AddCommentCommand("de Luis")).fromReporter()).isTrue();
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());
        assertThat(comments.add(a, new AddCommentCommand("del personal")).fromReporter()).isFalse();

        service.split(a, a, "no es la misma", UUID.randomUUID());

        assertThat(service.findById(a).reporterId()).isEqualTo(ana);
        assertThat(comments.findForIncident(a, 20, null).items())
                .extracting(CommentResponse::body, CommentResponse::fromReporter)
                .containsExactly(tuple("del personal", false), tuple("de Luis", true));
    }

    @Test
    void split_repeatedWithSameKeyAndBody_returnsSameResultWithoutAnotherIncident() {
        long a = reportedBy(ana, "A", 36.70);
        long b = merged(a, luis);
        UUID key = UUID.randomUUID();
        IncidentSplitResponse first = service.split(a, b, "no es la misma", key);
        int incidents = countIncidents();

        IncidentSplitResponse second = service.split(a, b, "no es la misma", key);

        assertThat(second).isEqualTo(first);
        assertThat(countIncidents()).isEqualTo(incidents);
        assertThat(events.stream(IncidentReportSplit.class)).hasSize(1);
        assertThat(splitAudits()).hasSize(1);
        assertThatThrownBy(() -> service.split(a, b, "otro motivo", key))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void split_theOnlyReport_returns409AndChangesNothing() {
        long a = reportedBy(ana, "A", 36.70);
        as(operator, Role.OPERATOR);
        int incidents = countIncidents();

        assertThatThrownBy(() -> service.split(a, a, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotSplittableException.class);
        assertThat(countIncidents()).isEqualTo(incidents);
        assertThat(reportsIn(a)).containsExactly(a);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REJECTED", "CLOSED"})
    void split_onAFinalIncident_returns409AndChangesNothing(IncidentStatus status) {
        long a = reportedBy(ana, "A", 36.70);
        long b = merged(a, luis);
        jdbc.update("update incidents set status = ? where id = ?", status.name(), a);

        assertThatThrownBy(() -> service.split(a, b, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotSplittableException.class);
        assertThat(reportsIn(a)).containsExactly(a, b);
    }

    @Test
    void split_aReportThatIsNotOfTheIncident_returns404() {
        long a = reportedBy(ana, "A", 36.70);
        long b = merged(a, luis);
        long other = reportedBy(luis, "otra", 36.72);
        as(operator, Role.OPERATOR);

        assertThatThrownBy(() -> service.split(a, other, "x", UUID.randomUUID()))
                .isInstanceOf(ReportNotFoundException.class);
        assertThatThrownBy(() -> service.split(a, 999_999_999L, "x", UUID.randomUUID()))
                .isInstanceOf(ReportNotFoundException.class);
        // b está absorbida: para el personal es como si no existiera
        assertThatThrownBy(() -> service.split(b, b, "x", UUID.randomUUID()))
                .isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void split_withoutOperatorRole_isForbidden() {
        long a = reportedBy(ana, "A", 36.70);
        long b = merged(a, luis);
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR);

        assertThatThrownBy(() -> service.split(a, b, "x", UUID.randomUUID()))
                .isInstanceOf(ForbiddenException.class);
        assertThat(reportsIn(a)).containsExactly(a, b);
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private long reportedBy(long citizen, String title, double latitude) {
        as(citizen, Role.CITIZEN);
        return service.create(new ReportIncidentCommand(title, null, null, latitude, -4.4,
                LocationSource.MAP, null)).id();
    }

    // Un reporte de otro ciudadano unido en a; deja como usuario actual al operador
    private long merged(long a, long citizen) {
        long b = reportedBy(citizen, "duplicada", 36.70);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());
        return b;
    }

    private int countIncidents() {
        return jdbc.queryForObject("select count(*) from incidents where reporter_id in (?, ?)", Integer.class,
                ana, luis);
    }

    private List<Long> reportsIn(long incidentId) {
        return jdbc.queryForList("select id from reports where incident_id = ? order by id", Long.class, incidentId);
    }

    private Long commentIncident(long commentId) {
        return jdbc.queryForObject("select incident_id from comments where id = ?", Long.class, commentId);
    }

    private List<AuditableAction> splitAudits() {
        return events.stream(AuditableAction.class).filter(a -> a.action().equals("INCIDENT_SPLIT")).toList();
    }
}
