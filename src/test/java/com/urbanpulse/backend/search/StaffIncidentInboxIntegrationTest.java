package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.shared.geo.GeoPoint;
import com.urbanpulse.backend.urbancontext.ContextQuality;
import com.urbanpulse.backend.urbancontext.UrbanContextResponse;
import com.urbanpulse.backend.urbancontext.UrbanSource;
import com.urbanpulse.backend.urbancontext.domain.UrbanContextRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class StaffIncidentInboxIntegrationTest {

    private static final AtomicLong NEXT_REPORTER = new AtomicLong(930_000);
    private static final Instant CREATED_AT = Instant.parse("2026-11-02T10:00:00Z");

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private CatalogService catalogService;

    @MockitoBean
    private UserDirectory userDirectory;

    @Autowired
    private StaffIncidentInboxService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UrbanContextRepository urbanContextRepository;

    @Autowired
    private AssignmentRepository assignmentRepository;

    @Test
    @Transactional
    void search_byDistrictFillsThePageAcrossBatchesInsteadOfReturningAnEmptyOne() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long first = insert(reporterId, "first", IncidentPriority.URGENT);
        insert(reporterId, "second", IncidentPriority.HIGH);
        long third = insert(reporterId, "third", IncidentPriority.MEDIUM);
        saveContextWithDistrict(third, "district-7");

        StaffIncidentInboxFilters filters = new StaffIncidentInboxFilters(
                null, null, null, null, null, "district-7", null);
        // Spec search/011: el primer lote (first, second) no tiene coincidencias y se lee el siguiente
        var page = service.search(filters, 2, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(third);
        assertThat(page.nextPageToken()).isNull();
        assertThat(first).isLessThan(third);
    }

    @Test
    @Transactional
    void search_byDepartmentUsesOnlyCurrentAssignment() {
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long assignedToDepartment = insert(reporterId, "assigned", IncidentPriority.HIGH);
        long reassignedElsewhere = insert(reporterId, "reassigned", IncidentPriority.LOW);
        var oldAssignment = Assignment.start(reassignedElsewhere, 77L, 1L, CREATED_AT.minusSeconds(60));
        oldAssignment.end(CREATED_AT.minusSeconds(30));
        assignmentRepository.saveAllAndFlush(List.of(
                Assignment.start(assignedToDepartment, 77L, 1L, CREATED_AT),
                oldAssignment,
                Assignment.start(reassignedElsewhere, 78L, 1L, CREATED_AT)));
        when(catalogService.departmentExists(77L)).thenReturn(true);

        StaffIncidentInboxFilters filters = new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 77L);
        var page = service.search(filters, 20, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(assignedToDepartment);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    @Transactional
    @Tag("regression")
    void search_eachTechnicianOnlySeesWhatIsAssignedToTheirDepartments() {
        // spec search/017, criterios 1 y 2: dos técnicos de departamentos distintos con los mismos filtros
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long lighting = insert(reporterId, "lighting", IncidentPriority.HIGH);
        long roads = insert(reporterId, "roads", IncidentPriority.HIGH);
        assignmentRepository.saveAllAndFlush(List.of(
                Assignment.start(lighting, 87L, 1L, CREATED_AT),
                Assignment.start(roads, 88L, 1L, CREATED_AT)));
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(userDirectory.departmentIdsOf(501L)).thenReturn(Set.of(87L));
        when(userDirectory.departmentIdsOf(502L)).thenReturn(Set.of(88L));
        StaffIncidentInboxFilters reported = new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, null, null);

        when(currentUserService.currentUserId()).thenReturn(501L);
        var firstTechnician = service.search(reported, 20, null);
        when(currentUserService.currentUserId()).thenReturn(502L);
        var secondTechnician = service.search(reported, 20, null);

        assertThat(firstTechnician.items()).extracting(StaffIncidentSummary::id).containsExactly(lighting);
        assertThat(secondTechnician.items()).extracting(StaffIncidentSummary::id).containsExactly(roads);

        when(catalogService.departmentExists(87L)).thenReturn(true);
        StaffIncidentInboxFilters otherDepartment = new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 87L);
        assertThatThrownBy(() -> service.search(otherDepartment, 20, null)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @Transactional
    void search_mergedIncidents_returnsTheSurvivorWithAllItsReports() {
        // given: absorbed unida en survivor, con el reporte de cada una (spec incidents/020, criterio 2)
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long survivor = insert(reporterId, "survivor", IncidentPriority.HIGH);
        long absorbed = insert(reporterId, "absorbed", IncidentPriority.LOW);
        insertReport(survivor, survivor);
        insertReport(absorbed, survivor);
        jdbc.update("update incidents set merged_into_id = ? where id = ?", survivor, absorbed);
        assignmentRepository.saveAllAndFlush(List.of(
                Assignment.start(survivor, 79L, 1L, CREATED_AT), Assignment.start(absorbed, 79L, 1L, CREATED_AT)));
        when(catalogService.departmentExists(79L)).thenReturn(true);

        // when
        var page = service.search(new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 79L), 20, null);

        // then
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(survivor);
            assertThat(item.reportCount()).isEqualTo(2);
        });
    }

    private void insertReport(long reportId, long incidentId) {
        jdbc.update("""
                insert into reports (id, incident_id, reporter_id, title, latitude, longitude, location_source, created_at)
                select id, ?, reporter_id, title, latitude, longitude, location_source, created_at
                from incidents where id = ?""", incidentId, reportId);
    }

    private long insert(long reporterId, String title, IncidentPriority priority) {
        return jdbc.queryForObject("""
                insert into incidents (reporter_id, title, category_id, latitude, longitude, location_source,
                                       status, priority, created_at, updated_at)
                values (?, ?, 11, 36.72, -4.42, 'MAP', ?, ?, ?, ?)
                returning id""",
                Long.class,
                reporterId,
                title,
                IncidentStatus.REPORTED.name(),
                priority.name(),
                Timestamp.from(CREATED_AT),
                Timestamp.from(CREATED_AT));
    }

    private void saveContextWithDistrict(Long incidentId, String districtExternalId) {
        var district = new UrbanContextResponse.TerritoryMatch(
                districtExternalId, "Distrito " + districtExternalId, UrbanSource.DISTRICTS);
        var snapshot = new UrbanContextResponse(incidentId, new GeoPoint(36.72, -4.42),
                CREATED_AT, CREATED_AT, ContextQuality.UNAVAILABLE, List.of(), List.of(district),
                List.of(), List.of(), null, 100);
        int inserted = urbanContextRepository.insertIfAbsent(
                incidentId, JsonMapper.builder().build().writeValueAsString(snapshot), null);
        assertThat(inserted).isEqualTo(1);
    }
}
