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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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

    @ParameterizedTest
    @EnumSource(StaffInboxOrder.class)
    @Transactional
    void search_byDepartment_everyPageInEveryOrder_returnsEachIncidentOnceAndInOrder(StaffInboxOrder order) {
        // given: spec search/019, criterios 1 a 3. Un día solo de este test, con 24 incidencias: 1 de cada 3 es del 91,
        // otra del 92 y otra se reasignó del 91 a un departamento ajeno
        LocalDate day = LocalDate.of(2031, 3, 10);
        long reporterId = NEXT_REPORTER.getAndIncrement();
        List<Long> all = new ArrayList<>();
        List<Long> of91 = new ArrayList<>();
        List<Long> of92 = new ArrayList<>();
        List<Assignment> assignments = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            // Las fechas se repiten de dos en dos, para que también cuente el desempate por id
            Instant createdAt = Instant.parse("2031-03-10T10:00:00Z").plusSeconds(i / 2);
            long id = insert(reporterId, "incident " + i, IncidentPriority.values()[i % 4], createdAt);
            all.add(id);
            if (i % 3 == 0) {
                of91.add(id);
                assignments.add(Assignment.start(id, 91L, 1L, createdAt));
            } else if (i % 3 == 1) {
                of92.add(id);
                assignments.add(Assignment.start(id, 92L, 1L, createdAt));
            } else {
                Assignment previous = Assignment.start(id, 91L, 1L, createdAt);
                previous.end(createdAt.plusSeconds(1));
                assignments.add(previous);
                assignments.add(Assignment.start(id, 93L, 1L, createdAt.plusSeconds(1)));
            }
        }
        assignmentRepository.saveAllAndFlush(assignments);
        when(catalogService.departmentExists(91L)).thenReturn(true);
        when(userDirectory.departmentIdsOf(503L)).thenReturn(Set.of(91L, 92L));
        when(currentUserService.currentUserId()).thenReturn(503L);

        // when: el orden de referencia es el de la bandeja sin límite de departamento
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        List<Long> everything = walk(day, order, null, 24);
        List<Long> operator = walk(day, order, 91L, 2);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        List<Long> admin = walk(day, order, 91L, 2);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        List<Long> technician = walk(day, order, null, 2);
        List<Long> technicianOf91 = walk(day, order, 91L, 2);

        // then
        assertThat(everything).containsExactlyInAnyOrderElementsOf(all);
        List<Long> expected91 = everything.stream().filter(of91::contains).toList();
        assertThat(operator).isEqualTo(expected91);
        assertThat(admin).isEqualTo(expected91);
        assertThat(technicianOf91).isEqualTo(expected91);
        assertThat(technician).isEqualTo(everything.stream()
                .filter(id -> of91.contains(id) || of92.contains(id)).toList());
    }

    /** Los ids de todas las páginas de ese día, siguiendo nextPageToken. */
    private List<Long> walk(LocalDate day, StaffInboxOrder order, Long departmentId, int pageSize) {
        var filters = new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, day, day, null, null, departmentId);
        List<Long> ids = new ArrayList<>();
        String token = null;
        do {
            var page = service.search(filters, order, pageSize, token);
            page.items().forEach(item -> ids.add(item.id()));
            token = page.nextPageToken();
        } while (token != null);
        return ids;
    }

    @Test
    @Transactional
    void search_departmentWithOnlyEndedAssignments_getsAnEmptyPageAndNoMorePages() {
        // given: spec search/019, criterio 5. Con páginas de 1 quedan más incidencias por leer
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long incident = insert(reporterId, "first", IncidentPriority.URGENT);
        insert(reporterId, "second", IncidentPriority.URGENT);
        Assignment ended = Assignment.start(incident, 94L, 1L, CREATED_AT);
        ended.end(CREATED_AT.plusSeconds(1));
        assignmentRepository.saveAndFlush(ended);
        when(catalogService.departmentExists(94L)).thenReturn(true);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));

        // when
        var page = service.search(new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 94L), 1, null);

        // then
        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    @Transactional
    void search_byDepartmentAndDistrict_returnsOnlyWhatMatchesBoth() {
        // given: spec search/019, criterio 4
        long reporterId = NEXT_REPORTER.getAndIncrement();
        long both = insert(reporterId, "both", IncidentPriority.LOW);
        long onlyDepartment = insert(reporterId, "only department", IncidentPriority.HIGH);
        long onlyDistrict = insert(reporterId, "only district", IncidentPriority.HIGH);
        assignmentRepository.saveAllAndFlush(List.of(
                Assignment.start(both, 95L, 1L, CREATED_AT), Assignment.start(onlyDepartment, 95L, 1L, CREATED_AT)));
        saveContextWithDistrict(both, "district-8");
        saveContextWithDistrict(onlyDistrict, "district-8");
        when(catalogService.departmentExists(95L)).thenReturn(true);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));

        // when
        var page = service.search(new StaffIncidentInboxFilters(
                Set.of(IncidentStatus.REPORTED), null, null, null, null, "district-8", 95L), 20, null);

        // then
        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(both);
    }

    private void insertReport(long reportId, long incidentId) {
        jdbc.update("""
                insert into reports (id, incident_id, reporter_id, title, latitude, longitude, location_source, created_at)
                select id, ?, reporter_id, title, latitude, longitude, location_source, created_at
                from incidents where id = ?""", incidentId, reportId);
    }

    private long insert(long reporterId, String title, IncidentPriority priority) {
        return insert(reporterId, title, priority, CREATED_AT);
    }

    private long insert(long reporterId, String title, IncidentPriority priority, Instant createdAt) {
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
                Timestamp.from(createdAt),
                Timestamp.from(createdAt));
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
