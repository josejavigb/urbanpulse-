package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentSearchCandidate;
import com.urbanpulse.backend.incidents.IncidentSearchCandidatePage;
import com.urbanpulse.backend.incidents.IncidentSearchCriteria;
import com.urbanpulse.backend.incidents.IncidentSearchCursor;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.urbancontext.UrbanContextService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StaffIncidentInboxServiceTest {

    @Mock private CurrentUserService currentUserService;
    @Mock private CatalogService catalogService;
    @Mock private IncidentService incidentService;
    @Mock private AssignmentService assignmentService;
    @Mock private UrbanContextService urbanContextService;

    private StaffIncidentInboxService service;

    @BeforeEach
    void setUp() {
        service = new StaffIncidentInboxService(
                currentUserService, catalogService, incidentService, assignmentService, urbanContextService);
    }

    @Test
    void search_withoutStatusesUsesOperatorDefaults() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(incidentService.searchForStaff(any(), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(null, null, null, null, null, null, null), null, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), isNull(), eq(20));
        assertThat(criteria.getValue().statuses())
                .containsExactlyInAnyOrder(IncidentStatus.REPORTED, IncidentStatus.VALIDATED);
    }

    @Test
    void search_withoutStatusesUsesTechnicianAndAdminDefaults() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(incidentService.searchForStaff(any(), isNull(), eq(20)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(), false));

        service.search(filters(null, null, null, null, null, null, null), null, null);

        ArgumentCaptor<IncidentSearchCriteria> technicianCriteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(technicianCriteria.capture(), isNull(), eq(20));
        assertThat(technicianCriteria.getValue().statuses()).containsExactly(IncidentStatus.ASSIGNED);

        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        service.search(filters(null, null, null, null, null, null, null), null, null);
        ArgumentCaptor<IncidentSearchCriteria> adminCriteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService, times(2)).searchForStaff(adminCriteria.capture(), isNull(), eq(20));
        assertThat(adminCriteria.getAllValues().get(1).statuses())
                .containsExactlyInAnyOrder(IncidentStatus.values());
    }

    @Test
    void search_combinesFiltersAndUsesInclusiveMalagaDayBoundaries() {
        when(catalogService.categoryExists(15L)).thenReturn(true);
        when(catalogService.departmentExists(6L)).thenReturn(true);
        when(assignmentService.incidentIdsAssignedTo(6L)).thenReturn(List.of(81L));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(81L), "district-a"))
                .thenReturn(List.of(81L));
        when(incidentService.searchForStaff(any(), isNull(), eq(10)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(candidate(81L, IncidentStatus.VALIDATED)), false));

        var result = service.search(filters(
                Set.of(IncidentStatus.VALIDATED), 15L, LocalDate.of(2026, 3, 29),
                LocalDate.of(2026, 3, 29), IncidentPriority.HIGH, "district-a", 6L), 10, null);

        ArgumentCaptor<IncidentSearchCriteria> criteria = ArgumentCaptor.forClass(IncidentSearchCriteria.class);
        verify(incidentService).searchForStaff(criteria.capture(), isNull(), eq(10));
        assertThat(criteria.getValue().statuses()).containsExactly(IncidentStatus.VALIDATED);
        assertThat(criteria.getValue().categoryId()).isEqualTo(15L);
        assertThat(criteria.getValue().priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(criteria.getValue().createdFromInclusive())
                .isEqualTo(LocalDate.of(2026, 3, 29).atStartOfDay(ZoneId.of("Europe/Madrid")).toInstant());
        assertThat(criteria.getValue().createdToExclusive())
                .isEqualTo(LocalDate.of(2026, 3, 30).atStartOfDay(ZoneId.of("Europe/Madrid")).toInstant());
        assertThat(result.items()).extracting(StaffIncidentSummary::id).containsExactly(81L);
        verify(assignmentService).incidentIdsAssignedTo(6L);
        verify(urbanContextService).filterIncidentIdsByDistrict(List.of(81L), "district-a");
    }

    @Test
    void search_whenDistrictLeavesNoResultsStillReturnsContinuationCursor() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        IncidentSearchCandidate first = candidate(91L, IncidentStatus.REPORTED);
        IncidentSearchCandidate second = candidate(92L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), isNull(), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(first, second), true));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(91L, 92L), "district-a"))
                .thenReturn(List.of());

        CursorPage<StaffIncidentSummary> firstPage = service.search(
                filters(null, null, null, null, null, "district-a", null), 2, null);

        assertThat(firstPage.items()).isEmpty();
        assertThat(firstPage.nextPageToken()).isNotBlank();
        IncidentSearchCandidate third = candidate(93L, IncidentStatus.REPORTED);
        when(incidentService.searchForStaff(any(), any(), eq(2)))
                .thenReturn(new IncidentSearchCandidatePage(List.of(third), false));
        when(urbanContextService.filterIncidentIdsByDistrict(List.of(93L), "district-a"))
                .thenReturn(List.of(93L));

        CursorPage<StaffIncidentSummary> secondPage = service.search(
                filters(null, null, null, null, null, "district-a", null), 2, firstPage.nextPageToken());

        ArgumentCaptor<IncidentSearchCursor> cursor = ArgumentCaptor.forClass(IncidentSearchCursor.class);
        verify(incidentService, times(2)).searchForStaff(any(), cursor.capture(), eq(2));
        assertThat(cursor.getAllValues().get(1)).isEqualTo(second.cursor());
        assertThat(secondPage.items()).extracting(StaffIncidentSummary::id).containsExactly(93L);
        assertThat(secondPage.nextPageToken()).isNull();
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
}
