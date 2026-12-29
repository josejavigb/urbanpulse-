package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.CursorPage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/** Lista de reportes de una incidencia para el personal (spec incidents/018, criterio 18). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentReportsIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(8_000_000);
    private final long operator = NEXT_USER.incrementAndGet();
    private final long ana = NEXT_USER.incrementAndGet();
    private final long luis = NEXT_USER.incrementAndGet();

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private TechnicianIncidentAccess technicianAccess;

    @Autowired
    private IncidentService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void findReports_afterMergeAndSplit_listsTheReportsOfEachIncidentNewestFirst() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());

        CursorPage<IncidentReportResponse> all = service.findReports(a, 20, null);

        assertThat(all.items()).extracting(IncidentReportResponse::id).containsExactly(b, a);
        assertThat(all.nextPageToken()).isNull();
        assertThat(all.items().get(0)).satisfies(report -> {
            assertThat(report.reporterId()).isEqualTo(luis);
            assertThat(report.title()).isEqualTo("Farola apagada");
            assertThat(report.latitude()).isEqualTo(36.7);
            assertThat(report.locationSource()).isEqualTo(LocationSource.MAP);
        });
        assertThatThrownBy(() -> service.findReports(b, 20, null)).isInstanceOf(IncidentNotFoundException.class);

        long c = service.split(a, a, "no era la misma", UUID.randomUUID()).newIncidentId();

        assertThat(service.findReports(a, 20, null).items()).extracting(IncidentReportResponse::id).containsExactly(b);
        assertThat(service.findReports(c, 20, null).items()).extracting(IncidentReportResponse::id).containsExactly(a);
    }

    @Test
    void findReports_withSameCreatedAt_pagesByIdDescWithoutGaps() {
        long a = reportedBy(ana);
        long b = reportedBy(luis);
        as(operator, Role.OPERATOR);
        service.merge(a, b, "duplicada", UUID.randomUUID());
        jdbc.update("update reports set created_at = timestamptz '2026-10-01 10:00:00+00' where incident_id = ?", a);

        CursorPage<IncidentReportResponse> first = service.findReports(a, 1, null);
        CursorPage<IncidentReportResponse> second = service.findReports(a, 1, first.nextPageToken());

        assertThat(first.items()).extracting(IncidentReportResponse::id).containsExactly(b);
        assertThat(second.items()).extracting(IncidentReportResponse::id).containsExactly(a);
        assertThat(second.nextPageToken()).isNull();
    }

    @Test
    void findReports_asTechnician_followsTheScopeOfTheDetail() {
        long a = reportedBy(ana);
        long technician = NEXT_USER.incrementAndGet();
        as(technician, Role.TECHNICIAN);
        when(technicianAccess.canSee(technician, a)).thenReturn(true, false);

        assertThat(service.findReports(a, 20, null).items()).hasSize(1);
        assertThatThrownBy(() -> service.findReports(a, 20, null)).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void findReports_withoutAStaffRole_isForbiddenEvenForAnUnknownIncident() {
        as(ana, Role.CITIZEN);
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);

        assertThatThrownBy(() -> service.findReports(999_999_999L, 20, null)).isInstanceOf(ForbiddenException.class);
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
}
