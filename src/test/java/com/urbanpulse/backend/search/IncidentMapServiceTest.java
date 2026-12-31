package com.urbanpulse.backend.search;

import com.urbanpulse.backend.identity.*;
import com.urbanpulse.backend.incidents.*;
import com.urbanpulse.backend.search.domain.DuplicateCandidateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class IncidentMapServiceTest {
    private final CurrentUserService identity = mock(CurrentUserService.class);
    private final CatalogService catalogs = mock(CatalogService.class);
    private final IncidentService incidents = mock(IncidentService.class);
    private final DuplicateCandidateRepository duplicates = mock(DuplicateCandidateRepository.class);
    private IncidentMapService service;

    @BeforeEach void setUp() { service = new IncidentMapService(identity, catalogs, incidents, duplicates); }

    @Test void search_confirmedDuplicates_areExcludedInsideTheQuery() {
        when(duplicates.findConfirmedDuplicateIncidentIds()).thenReturn(List.of(7L, 9L));
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(), false));
        service.search(filters("36.5", "37", "-4.5", "-4"), 2);
        var captor = ArgumentCaptor.forClass(IncidentMapCriteria.class);
        verify(incidents).findForMap(captor.capture());
        assertThat(captor.getValue().excludedIncidentIds()).containsExactlyInAnyOrder(7L, 9L);
        assertThat(captor.getValue().limit()).isEqualTo(2);
    }

    private IncidentMapFilters filters(String minLat, String maxLat, String minLon, String maxLon) {
        return new IncidentMapFilters(decimal(minLat), decimal(maxLat), decimal(minLon), decimal(maxLon),
                null, null, null, null, null);
    }
    private BigDecimal decimal(String value) { return value == null ? null : new BigDecimal(value); }
    private IncidentMapFilters valid() { return filters("36.5", "37", "-4.5", "-4"); }

    @Test void search_requiresOperatorAdminOrTechnician() {
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(), false));
        service.search(valid(), 500);
        verify(identity).requireAnyRole(Role.OPERATOR, Role.ADMIN, Role.TECHNICIAN);
        verify(incidents).findForMap(any());
    }

    @Test void search_unauthorized_checksRoleBeforeP2OrCatalog() {
        doThrow(new ForbiddenException()).when(identity).requireAnyRole(Role.OPERATOR, Role.ADMIN, Role.TECHNICIAN);
        assertThatThrownBy(() -> service.search(valid(), 500)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(incidents, catalogs);
    }

    @ParameterizedTest
    @CsvSource(value = {
            "NULL,37,-4.5,-4", "36.5,NULL,-4.5,-4", "36.5,37,NULL,-4", "36.5,37,-4.5,NULL",
            "36.5,36.5,-4.5,-4", "37,36.5,-4.5,-4", "36.5,37,-4,-4", "36.5,37,-4,-4.5",
            "-91,-90.5,-4.5,-4", "90,90.1,-4.5,-4", "36.5,37,-181,-180.5", "36.5,37,180,180.1",
            "36.5,37.0000000000001,-4.5,-4", "36.5,37,-4.5,-3.9999999999999"}, nullValues = "NULL")
    void search_invalidBounds_rejectsBeforeP2(String minLat, String maxLat, String minLon, String maxLon) {
        assertThatThrownBy(() -> service.search(filters(minLat, maxLat, minLon, maxLon), 500))
                .isInstanceOf(InvalidIncidentMapFilterException.class);
        verifyNoInteractions(incidents);
    }

    @Test void search_exactDecimalMaximum_acceptsAndDefaultsToAllStatuses() {
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(), false));
        service.search(filters("36.2213", "36.7213", "-4.9214", "-4.4214"), null);
        var captor = ArgumentCaptor.forClass(IncidentMapCriteria.class);
        verify(incidents).findForMap(captor.capture());
        assertThat(captor.getValue().limit()).isEqualTo(500);
        assertThat(captor.getValue().filters().statuses()).isEqualTo(EnumSet.allOf(IncidentStatus.class));
        verifyNoInteractions(catalogs);
    }

    @ParameterizedTest @ValueSource(ints = {-1, 0, 1001, Integer.MAX_VALUE})
    void search_invalidLimit_returnsValidationError(int limit) {
        assertThatThrownBy(() -> service.search(valid(), limit)).isInstanceOf(InvalidIncidentMapFilterException.class);
        verifyNoInteractions(incidents);
    }

    @Test void search_catalogAndEmptyStatuses_validateBeforeP2() {
        var f = valid();
        assertThatThrownBy(() -> service.search(new IncidentMapFilters(f.minLatitude(), f.maxLatitude(),
                f.minLongitude(), f.maxLongitude(), null, 4L, null, null, null), 1))
                .isInstanceOf(InvalidIncidentMapFilterException.class);
        assertThatThrownBy(() -> service.search(new IncidentMapFilters(f.minLatitude(), f.maxLatitude(),
                f.minLongitude(), f.maxLongitude(), Set.of(), null, null, null, null), 1))
                .isInstanceOf(InvalidIncidentMapFilterException.class);
        verifyNoInteractions(incidents);
    }

    @ParameterizedTest
    @CsvSource({"2026-03-29,2026-03-28T23:00:00Z,2026-03-29T22:00:00Z", "2026-10-25,2026-10-24T22:00:00Z,2026-10-25T23:00:00Z"})
    void search_dates_translateInclusiveMadridDaysAcrossDst(String date, Instant from, Instant to) {
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(), false));
        var f = valid();
        service.search(new IncidentMapFilters(f.minLatitude(), f.maxLatitude(), f.minLongitude(), f.maxLongitude(),
                null, null, null, LocalDate.parse(date), LocalDate.parse(date)), 1);
        var captor = ArgumentCaptor.forClass(IncidentMapCriteria.class);
        verify(incidents).findForMap(captor.capture());
        assertThat(captor.getValue().filters().createdFromInclusive()).isEqualTo(from);
        assertThat(captor.getValue().filters().createdToExclusive()).isEqualTo(to);
    }

    @Test void search_invertedOrOverflowingDates_rejects() {
        var f = valid();
        for (var dates : List.of(new LocalDate[]{LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 1)},
                new LocalDate[]{null, LocalDate.MAX})) {
            assertThatThrownBy(() -> service.search(new IncidentMapFilters(f.minLatitude(), f.maxLatitude(),
                    f.minLongitude(), f.maxLongitude(), null, null, null, dates[0], dates[1]), 1))
                    .isInstanceOf(InvalidIncidentMapFilterException.class);
        }
        verifyNoInteractions(incidents);
    }

    @Test void search_points_mapsAllFieldsAndCallsFacadeOnce() {
        when(catalogs.categoryExists(4L)).thenReturn(true);
        var point = new IncidentMapCandidate(123L, "Farola", IncidentStatus.VALIDATED, 4L,
                IncidentPriority.HIGH, 36.7213, -4.4214, Instant.parse("2026-11-10T09:30:00Z"), "Calle Larios, 5", 3);
        when(incidents.findForMap(any())).thenReturn(new IncidentMapResult(List.of(point), true));
        var f = valid();
        var result = service.search(new IncidentMapFilters(f.minLatitude(), f.maxLatitude(), f.minLongitude(),
                f.maxLongitude(), Set.of(IncidentStatus.VALIDATED), 4L, IncidentPriority.HIGH, null, null), 1000);
        assertThat(result.truncated()).isTrue();
        assertThat(result.items()).containsExactly(new IncidentMapPoint(123L, "Farola", IncidentStatus.VALIDATED,
                4L, IncidentPriority.HIGH, 36.7213, -4.4214, point.createdAt(), point.normalizedAddress(), 3));
        verify(incidents).findForMap(any());
        verifyNoMoreInteractions(incidents);
    }
}
