package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.search.domain.IndicatorsRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IndicatorsServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 2);
    private static final LocalDate TO = LocalDate.of(2026, 11, 22);

    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final UserDirectory directory = mock(UserDirectory.class);
    private final AssignmentService assignments = mock(AssignmentService.class);
    private final IndicatorsRepository repository = mock(IndicatorsRepository.class);
    private final IndicatorsService service = new IndicatorsService(currentUser, directory, assignments,
            new IndicatorsCalculator(repository));

    private static IndicatorsFilters filters(Long departmentId, IndicatorSeries series) {
        return new IndicatorsFilters(FROM, TO, null, null, null, null, departmentId, series);
    }

    @BeforeEach
    void setUp() {
        when(currentUser.currentUserId()).thenReturn(7L);
        when(repository.totals(any())).thenReturn(new IndicatorsRepository.Totals(3, 3, 1, 1, 1, 0, 0));
        when(repository.resolution(any())).thenReturn(new IndicatorsRepository.Resolution(10.0, 20.0, 1));
        when(repository.byStatus(any())).thenReturn(List.of(new IndicatorsRepository.Group<>(IncidentStatus.RESOLVED, 1L)));
    }

    private IndicatorsRepository.Filter queriedFilter() {
        ArgumentCaptor<IndicatorsRepository.Filter> filter = ArgumentCaptor.forClass(IndicatorsRepository.Filter.class);
        verify(repository).totals(filter.capture());
        return filter.getValue();
    }

    @Test
    void operator_seesEverythingWithoutAskingForAssignments() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));

        IndicatorsResponse response = service.indicators(filters(null, null));

        assertThat(response.totals().incidents()).isEqualTo(3);
        assertThat(response.scope().departmentScoped()).isFalse();
        assertThat(response.series()).isNull();
        assertThat(queriedFilter().incidentIds()).isNull();
        verifyNoInteractions(directory, assignments);
    }

    @Test
    void operatorWithDepartment_countsOnlyWhatIsAssignedNowToIt() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(assignments.incidentIdsAssignedTo(4L)).thenReturn(List.of(10L, 11L));

        service.indicators(filters(4L, null));

        assertThat(queriedFilter().incidentIds()).containsExactlyInAnyOrder(10L, 11L);
    }

    @Test
    void technician_countsOnlyIncidentsAssignedNowToHisDepartments() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(directory.departmentIdsOf(7L)).thenReturn(Set.of(4L, 5L));
        when(assignments.incidentIdsAssignedTo(4L)).thenReturn(List.of(10L));
        when(assignments.incidentIdsAssignedTo(5L)).thenReturn(List.of(20L, 21L));

        IndicatorsResponse response = service.indicators(filters(null, null));

        assertThat(response.scope().departmentScoped()).isTrue();
        assertThat(queriedFilter().incidentIds()).containsExactlyInAnyOrder(10L, 20L, 21L);
    }

    @Test
    void technicianWithoutDepartments_getsZerosWithoutQueryingTheTable() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(directory.departmentIdsOf(7L)).thenReturn(Set.of());

        IndicatorsResponse response = service.indicators(filters(null, IndicatorSeries.WEEK));

        assertThat(response.totals()).isEqualTo(new IndicatorsResponse.Totals(0, 0, 0, 0, 0, 0, 0));
        assertThat(response.byStatus()).isEmpty();
        assertThat(response.byDistrict()).isEmpty();
        assertThat(response.resolutionTime()).isEqualTo(new IndicatorsResponse.ResolutionTime(null, null, 0));
        assertThat(response.series()).hasSize(3).allSatisfy(week -> {
            assertThat(week.created()).isZero();
            assertThat(week.resolved()).isZero();
        });
        verify(repository, never()).totals(any());
    }

    @Test
    void technicianWithADepartmentThatIsNotHis_isForbidden() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(directory.departmentIdsOf(7L)).thenReturn(Set.of(4L));

        assertThatThrownBy(() -> service.indicators(filters(9L, null))).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(assignments);
        verify(repository, never()).totals(any());
    }

    @Test
    void technicianWithHisOwnDepartment_countsOnlyThatOne() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(directory.departmentIdsOf(7L)).thenReturn(Set.of(4L, 5L));
        when(assignments.incidentIdsAssignedTo(5L)).thenReturn(List.of(20L));

        service.indicators(filters(5L, null));

        assertThat(queriedFilter().incidentIds()).containsExactly(20L);
        verify(assignments, never()).incidentIdsAssignedTo(4L);
    }

    @Test
    void aFailingSourceOfTheScope_propagatesAndNoAggregateIsReturned() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(directory.departmentIdsOf(7L)).thenThrow(new IllegalStateException("caída"));

        assertThatThrownBy(() -> service.indicators(filters(null, null))).isInstanceOf(IllegalStateException.class);
        verify(repository, never()).totals(any());
    }

    @Test
    void weeklySeries_hasOneEntryPerWeekFromMondayAndZerosWhereNothingHappened() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.ADMIN));
        when(repository.weekly(any())).thenReturn(List.of(
                new IndicatorsRepository.WeekCount(LocalDate.of(2026, 11, 9), 4, 2)));

        IndicatorsResponse response = service.indicators(new IndicatorsFilters(LocalDate.of(2026, 11, 4), TO, null,
                null, null, null, null, IndicatorSeries.WEEK));

        assertThat(response.series()).extracting(IndicatorsResponse.WeekPoint::weekStart).containsExactly(
                LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 16));
        assertThat(response.series().get(1)).isEqualTo(new IndicatorsResponse.WeekPoint(LocalDate.of(2026, 11, 9), 4, 2));
        assertThat(response.series().get(0).created()).isZero();
    }

    @Test
    void invalidRange_isRejectedBeforeQueryingTheTable() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));

        assertThatThrownBy(() -> service.indicators(new IndicatorsFilters(TO, FROM, null, null, null, null, null, null)))
                .isInstanceOf(InvalidIndicatorsFilterException.class);
        assertThatThrownBy(() -> service.indicators(new IndicatorsFilters(LocalDate.of(2025, 1, 1),
                LocalDate.of(2026, 1, 2), null, null, null, null, null, null)))
                .isInstanceOf(InvalidIndicatorsFilterException.class);
        assertThatThrownBy(() -> service.indicators(new IndicatorsFilters(null, TO, null, null, null, null, null, null)))
                .isInstanceOf(InvalidIndicatorsFilterException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void exactly366Days_isAccepted() {
        when(currentUser.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));

        service.indicators(new IndicatorsFilters(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1), null, null, null,
                null, null, null));

        verify(repository).totals(any());
    }
}
