package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentSearchCandidate;
import com.urbanpulse.backend.incidents.IncidentSearchCandidatePage;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentSearchOrder;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StaffIncidentInboxServiceTest {

    @Mock private CurrentUserService currentUserService;
    @Mock private CatalogService catalogService;
    @Mock private IncidentService incidentService;
    @Mock private AssignmentService assignmentService;
    @Mock private UrbanContextService urbanContextService;
    @Mock private UserDirectory userDirectory;

    private StaffIncidentInboxService service;

    @BeforeEach
    void setUp() {
        service = new StaffIncidentInboxService(
                currentUserService, catalogService, incidentService, assignmentService, urbanContextService,
                userDirectory);
    }

    @Test
    void search_withoutStatusesUsesOperatorDefaults() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(null, null, null, null, null, null, null), null, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20));
        assertThat(criteria.getValue().statuses())
                .containsExactlyInAnyOrder(IncidentStatus.REPORTED, IncidentStatus.VALIDATED);
    }

    @Test
    @Tag("regression")
    void search_operatorWithDepartmentAndWithoutStatuses_looksInEveryStatus() {
        // Las reportadas y validadas no tienen departamento todavía: con ellas por defecto, la bandeja salía vacía
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(catalogService.departmentExists(6L)).thenReturn(true);
        when(assignmentService.incidentIdsAssignedTo(6L)).thenReturn(List.of(7L));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(7L, IncidentStatus.IN_PROGRESS)), false));

        var page = service.search(filters(null, null, null, null, null, null, 6L), null, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20));
        assertThat(criteria.getValue().statuses()).containsExactlyInAnyOrder(IncidentStatus.values());
        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(7L);
    }

    @Test
    void search_operatorWithDepartmentAndStatuses_keepsTheStatuses() {
        when(catalogService.departmentExists(6L)).thenReturn(true);
        when(assignmentService.incidentIdsAssignedTo(6L)).thenReturn(List.of(7L));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(Set.of(IncidentStatus.RESOLVED), null, null, null, null, null, 6L), null, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20));
        assertThat(criteria.getValue().statuses()).containsExactly(IncidentStatus.RESOLVED);
    }

    @Test
    void search_withoutStatusesUsesTechnicianAndAdminDefaults() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        givenTechnicianWith(Set.of(2L));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(null, null, null, null, null, null, null), null, null);

        ArgumentCaptor<IncidentSearchCriteria> technicianCriteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(technicianCriteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20));
        assertThat(technicianCriteria.getValue().statuses()).containsExactly(IncidentStatus.ASSIGNED);

        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        service.search(filters(null, null, null, null, null, null, null), null, null);
        ArgumentCaptor<IncidentSearchCriteria> adminCriteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService, times(2)).searchForStaff(adminCriteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20));
        assertThat(adminCriteria.getAllValues().get(1).statuses())
                .containsExactlyInAnyOrder(IncidentStatus.values());
    }

    @Test
    void search_combinesFiltersAndUsesInclusiveMalagaDayBoundaries() {
        when(catalogService.categoryExists(15L)).thenReturn(true);
        when(catalogService.departmentExists(6L)).thenReturn(true);
        givenAssigned(Set.of(6L), 81L);
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(81L), "district-a"))
                .thenReturn(List.of(81L));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(10)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(81L, IncidentStatus.VALIDATED)), false));

        var result = service.search(filters(
                Set.of(IncidentStatus.VALIDATED), 15L, LocalDate.of(2026, 3, 29),
                LocalDate.of(2026, 3, 29), IncidentPriority.HIGH, "district-a", 6L), 10, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(10));
        assertThat(criteria.getValue().statuses()).containsExactly(IncidentStatus.VALIDATED);
        assertThat(criteria.getValue().categoryId()).isEqualTo(15L);
        assertThat(criteria.getValue().priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(criteria.getValue().createdFromInclusive())
                .isEqualTo(LocalDate.of(2026, 3, 29).atStartOfDay(ZoneId.of("Europe/Madrid")).toInstant());
        assertThat(criteria.getValue().createdToExclusive())
                .isEqualTo(LocalDate.of(2026, 3, 30).atStartOfDay(ZoneId.of("Europe/Madrid")).toInstant());
        assertThat(result.items()).extracting(StaffIncidentSummary::id).containsExactly(81L);
        verify(assignmentService).assignedAmong(List.of(81L), Set.of(6L));
        verify(urbanContextService).filterIncidentIdsByDistrict(List.of(81L), "district-a");
    }

    @Test
    void search_withDistrictReadsMoreBatchesUntilThePageIsFull() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        IncidentSearchCandidate first = candidate(91L, IncidentStatus.REPORTED);
        IncidentSearchCandidate second = candidate(92L, IncidentStatus.REPORTED);
        IncidentSearchCandidate third = candidate(93L, IncidentStatus.REPORTED);
        IncidentSearchCandidate fourth = candidate(94L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(first, second), true));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), eq(second.cursor()), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(third, fourth), false));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(91L, 92L), "district-a"))
                .thenReturn(List.of(92L));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(93L, 94L), "district-a"))
                .thenReturn(List.of(93L, 94L));

        CursorPage<StaffIncidentSummary> page = service.search(
                filters(null, null, null, null, null, "district-a", null), 2, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(92L, 93L);
        assertThat(page.nextPageToken()).isNotBlank();
        IncidentSearchCandidate fifth = candidate(95L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), eq(third.cursor()), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(fourth, fifth), false));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(94L, 95L), "district-a"))
                .thenReturn(List.of(94L));

        CursorPage<StaffIncidentSummary> next = service.search(
                filters(null, null, null, null, null, "district-a", null), 2, page.nextPageToken());

        assertThat(next.items()).extracting(StaffIncidentSummary::id).containsExactly(94L);
        assertThat(next.nextPageToken()).isNull();
    }

    @Test
    void search_acrossBatches_countsReportsOnceAndOnlyForThePage() {
        // given: dos lotes; el distrito descarta la 91 y la página se llena antes de la 94
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        IncidentSearchCandidate second = candidate(92L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(
                        List.of(candidate(91L, IncidentStatus.REPORTED), second), true));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), eq(second.cursor()), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(
                        List.of(candidate(93L, IncidentStatus.REPORTED), candidate(94L, IncidentStatus.REPORTED)), false));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(91L, 92L), "district-a")).thenReturn(List.of(92L));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(93L, 94L), "district-a"))
                .thenReturn(List.of(93L, 94L));
        when(incidentService.reportCountsOf(List.of(92L, 93L))).thenReturn(Map.of(92L, 3, 93L, 1));

        // when
        var page = service.search(filters(null, null, null, null, null, "district-a", null), 2, null);

        // then
        assertThat(page.items()).extracting(StaffIncidentSummary::reportCount).containsExactly(3, 1);
        verify(incidentService, times(1)).reportCountsOf(any());
    }

    @Test
    void search_stopsAfterMaxBatchesAndContinuesFromTheLastReadIncident() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), any(), eq(1)))
                .thenAnswer(invocation -> {
                    IncidentSearchCursor after = invocation.getArgument(2);
                    long id = after == null ? 100L : after.id() + 1;
                    return new IncidentSearchCandidatePage(List.of(candidate(id, IncidentStatus.REPORTED)), true);
                });
        when(urbanContextService.filterIncidentIdsByDistrict(any(), eq("district-a"))).thenReturn(List.of());

        CursorPage<StaffIncidentSummary> page = service.search(
                filters(null, null, null, null, null, "district-a", null), 1, null);

        assertThat(page.items()).isEmpty();
        verify(incidentService, times(StaffIncidentInboxService.MAX_BATCHES))
                .searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), any(), eq(1));
        // Sin incidencias en la página no se pide el recuento de ninguna de las leídas (spec incidents/020)
        verify(incidentService).reportCountsOf(List.of());
        reset(incidentService);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), any(), eq(1)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(null, null, null, null, null, "district-a", null), 1, page.nextPageToken());

        ArgumentCaptor<IncidentSearchCursor> cursor = ArgumentCaptor.forClass(IncidentSearchCursor.class);
        verify(incidentService).searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), cursor.capture(), eq(1));
        assertThat(cursor.getValue().id()).isEqualTo(100L + StaffIncidentInboxService.MAX_BATCHES - 1);
    }

    @Test
    void search_newestOrderIsPassedToIncidentsAndKeptInTheToken() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        IncidentSearchCandidate first = candidate(71L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.NEWEST), any(), eq(1)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(first), true));

        CursorPage<StaffIncidentSummary> page = service.search(
                filters(null, null, null, null, null, null, null), StaffInboxOrder.NEWEST, 1, null);
        service.search(filters(null, null, null, null, null, null, null), StaffInboxOrder.NEWEST, 1,
                page.nextPageToken());

        ArgumentCaptor<IncidentSearchCursor> cursor = ArgumentCaptor.forClass(IncidentSearchCursor.class);
        verify(incidentService, times(2)).searchForStaff(any(), eq(IncidentSearchOrder.NEWEST), cursor.capture(), eq(1));
        assertThat(cursor.getAllValues().get(1)).isEqualTo(first.cursor());
        assertThatThrownBy(() -> service.search(
                filters(null, null, null, null, null, null, null), StaffInboxOrder.OLDEST, 1, page.nextPageToken()))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
    }

    @Test
    void search_acceptsATokenFromBeforeTheOrderAsPriority() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), any(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));
        String legacyToken = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("HIGH|2026-11-02T10:00:00Z|81".getBytes(StandardCharsets.UTF_8));

        service.search(filters(null, null, null, null, null, null, null), 20, legacyToken);

        ArgumentCaptor<IncidentSearchCursor> cursor = ArgumentCaptor.forClass(IncidentSearchCursor.class);
        verify(incidentService).searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), cursor.capture(), eq(20));
        assertThat(cursor.getValue()).isEqualTo(new IncidentSearchCursor(
                IncidentPriority.HIGH, Instant.parse("2026-11-02T10:00:00Z"), 81L));
    }

    @Test
    void search_invalidCategoryRejectsBeforeQueryingIncidents() {
        when(catalogService.categoryExists(404L)).thenReturn(false);

        assertThatThrownBy(() -> service.search(
                filters(null, 404L, null, null, null, null, null), 20, null))
                .isInstanceOf(InvalidStaffInboxFilterException.class)
                .hasMessageContaining("categoryId");
        verifyNoInteractions(incidentService, assignmentService, urbanContextService);
    }

    private static StaffIncidentInboxFilters filters(Set<IncidentStatus> statuses, Long categoryId,
                                                     LocalDate from, LocalDate to, IncidentPriority priority,
                                                     String districtId, Long departmentId) {
        return new StaffIncidentInboxFilters(statuses, categoryId, from, to, priority, districtId, departmentId);
    }

    private static IncidentSearchCandidate candidate(Long id, IncidentStatus status) {
        Instant createdAt = Instant.parse("2026-11-02T10:00:00Z");
        return new IncidentSearchCandidate(
                id, "Incidencia " + id, status, 15L, IncidentPriority.HIGH, createdAt, createdAt);
    }

    // --- Ámbito del técnico (spec search/017) ---

    @Test
    @Tag("regression")
    void search_technicianOnlySeesWhatIsAssignedToTheirDepartments() {
        // criterio 1: la 7 es de su departamento 2 y la 8 de otro
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        givenTechnicianWith(Set.of(2L, 3L), 7L);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(7L, IncidentStatus.ASSIGNED), candidate(8L, IncidentStatus.ASSIGNED)), false));

        var page = service.search(filters(null, null, null, null, null, null, null), null, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(7L);
        verify(assignmentService).assignedAmong(List.of(7L, 8L), Set.of(2L, 3L));
    }

    @Test
    void search_technicianWithOneOfTheirDepartments_onlyThatDepartment() {
        // criterio 2
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(catalogService.departmentExists(3L)).thenReturn(true);
        when(currentUserService.currentUserId()).thenReturn(5L);
        when(userDirectory.departmentIdsOf(5L)).thenReturn(Set.of(2L, 3L));
        givenAssigned(Set.of(3L), 8L);
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(7L, IncidentStatus.ASSIGNED), candidate(8L, IncidentStatus.ASSIGNED)), false));

        var page = service.search(filters(null, null, null, null, null, null, 3L), null, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(8L);
        verify(assignmentService).assignedAmong(List.of(7L, 8L), Set.of(3L));
    }

    @Test
    @Tag("regression")
    void search_technicianWithAnotherDepartment_isForbidden() {
        // criterio 2
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(catalogService.departmentExists(9L)).thenReturn(true);
        when(currentUserService.currentUserId()).thenReturn(5L);
        when(userDirectory.departmentIdsOf(5L)).thenReturn(Set.of(2L));

        assertThatThrownBy(() -> service.search(filters(null, null, null, null, null, null, 9L), null, null))
                .isInstanceOf(ForbiddenException.class);
        verify(incidentService, never()).searchForStaff(any(), any(), any(), anyInt());
    }

    @Test
    void search_technicianWithoutDepartments_getsAnEmptyPage() {
        // criterio 3
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(currentUserService.currentUserId()).thenReturn(5L);
        when(userDirectory.departmentIdsOf(5L)).thenReturn(Set.of());

        var page = service.search(filters(null, null, null, null, null, null, null), null, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNull();
        verify(incidentService, never()).searchForStaff(any(), any(), any(), anyInt());
    }

    @Test
    void search_operatorIsNotLimitedToAnyDepartment() {
        // criterio 4
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(7L, IncidentStatus.ASSIGNED), candidate(8L, IncidentStatus.ASSIGNED)), false));

        var page = service.search(filters(null, null, null, null, null, null, null), null, null);

        assertThat(page.items()).extracting(StaffIncidentSummary::id).containsExactly(7L, 8L);
        verify(userDirectory, never()).departmentIdsOf(any());
        verifyNoInteractions(assignmentService);
    }

    // --- Filtro por departamento, por lotes (spec search/019) ---

    @Test
    void search_departmentWithNothingAssigned_getsAnEmptyPageWithoutReadingIncidents() {
        // criterio 5
        when(catalogService.departmentExists(6L)).thenReturn(true);
        when(assignmentService.hasAssigned(Set.of(6L))).thenReturn(false);

        var page = service.search(filters(Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 6L), 20, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNull();
        verifyNoInteractions(incidentService);
    }

    @Test
    void search_byDepartment_onlyAsksLifecycleAboutTheIdsOfEachBatch() {
        // criterio 6: siempre quedan incidencias y ninguna es del departamento
        when(catalogService.departmentExists(6L)).thenReturn(true);
        givenAssigned(Set.of(6L));
        when(incidentService.searchForStaff(any(), eq(IncidentSearchOrder.PRIORITY), any(), eq(1)))
                .thenAnswer(invocation -> {
                    IncidentSearchCursor after = invocation.getArgument(2);
                    long id = after == null ? 100L : after.id() + 1;
                    return new IncidentSearchCandidatePage(List.of(candidate(id, IncidentStatus.REPORTED)), true);
                });

        var page = service.search(filters(Set.of(IncidentStatus.REPORTED), null, null, null, null, null, 6L), 1, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.nextPageToken()).isNotBlank();
        verify(assignmentService).hasAssigned(Set.of(6L));
        for (long id = 100; id < 100 + StaffIncidentInboxService.MAX_BATCHES; id++) {
            verify(assignmentService).assignedAmong(List.of(id), Set.of(6L));
        }
        verifyNoMoreInteractions(assignmentService);
    }

    private void givenTechnicianWith(Set<Long> departments, Long... assigned) {
        when(currentUserService.currentUserId()).thenReturn(5L);
        when(userDirectory.departmentIdsOf(5L)).thenReturn(departments);
        givenAssigned(departments, assigned);
    }

    private void givenAssigned(Set<Long> departments, Long... assigned) {
        when(assignmentService.hasAssigned(departments)).thenReturn(true);
        when(assignmentService.assignedAmong(any(), eq(departments))).thenReturn(Set.of(assigned));
    }
}
