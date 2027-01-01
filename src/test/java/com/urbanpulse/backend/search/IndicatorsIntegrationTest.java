package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.AssignmentService;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Los agregados contra PostgreSQL real (spec search/012, criterios 1 a 7 y 10 a 13). Las incidencias son de marzo de
 * 2019, para que no se mezclen con las filas que escriben el proyector y el relleno en los demás tests.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IndicatorsIntegrationTest {

    private static final LocalDate FROM = LocalDate.of(2019, 3, 4);   // lunes
    private static final LocalDate TO = LocalDate.of(2019, 3, 17);    // domingo de la semana siguiente
    private static final Instant MON = Instant.parse("2019-03-04T09:00:00Z");
    private static final long A = 980_001, B = 980_002, C = 980_003, D = 980_004, E = 980_005, OUTSIDE = 980_006;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoBean
    private AssignmentService assignmentService;

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private IndicatorsService service;

    @Autowired
    private CacheManager cacheManager;

    private static Instant days(Instant from, double days) {
        return from.plusSeconds(Math.round(days * 86_400));
    }

    @BeforeEach
    void setUp() {
        // La caché no es de estos tests: ninguno puede ver el resultado de otro (spec search/015)
        cacheManager.getCache("indicators").clear();
        // A: resuelta a las 10 h, en dos distritos; prioridad alta; departamento 4
        writer.created(A, 1L, MON);
        writer.status(A, IncidentStatus.ASSIGNED, days(MON, 0.1));
        writer.status(A, IncidentStatus.RESOLVED, days(MON, 10.0 / 24));
        writer.priority(A, IncidentPriority.HIGH, days(MON, 0.05));
        writer.department(A, 4L, days(MON, 0.1));
        writer.districts(A, List.of("centro", "este"), days(MON, 0.01));
        // B: en curso, departamento 4, en centro
        writer.created(B, 1L, days(MON, 1));
        writer.status(B, IncidentStatus.IN_PROGRESS, days(MON, 1.5));
        writer.department(B, 4L, days(MON, 1.2));
        writer.districts(B, List.of("centro"), days(MON, 1.01));
        // C: resuelta a las 30 h la semana siguiente; la tabla aún dice departamento 4, pero lifecycle ya la tiene en 5
        writer.created(C, 2L, days(MON, 7));
        writer.status(C, IncidentStatus.RESOLVED, days(MON, 7 + 30.0 / 24));
        writer.department(C, 4L, days(MON, 7.1));
        // D: recién reportada y sin distrito
        writer.created(D, 2L, days(MON, 8));
        // E: rechazada
        writer.created(E, null, days(MON, 9));
        writer.status(E, IncidentStatus.REJECTED, days(MON, 9.2));
        // Fuera del periodo: no cuenta
        writer.created(OUTSIDE, 1L, days(MON, 20));

        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.OPERATOR));
        when(assignmentService.incidentIdsAssignedTo(4L)).thenReturn(List.of(A, B));
        when(assignmentService.incidentIdsAssignedTo(5L)).thenReturn(List.of(C));
    }

    private IndicatorsResponse query(String districtId, Long departmentId, IndicatorSeries series) {
        return service.indicators(new IndicatorsFilters(FROM, TO, null, null, null, districtId, departmentId, series));
    }

    @Test
    void totalsAndGroups_matchTheIncidentsOfThePeriod() {
        IndicatorsResponse response = query(null, null, null);

        assertThat(response.totals()).isEqualTo(new IndicatorsResponse.Totals(5, 5, 1, 1, 2, 0, 1));
        assertThat(response.byStatus()).containsExactly(
                new IndicatorsResponse.StatusCount(IncidentStatus.IN_PROGRESS, 1),
                new IndicatorsResponse.StatusCount(IncidentStatus.REJECTED, 1),
                new IndicatorsResponse.StatusCount(IncidentStatus.REPORTED, 1),
                new IndicatorsResponse.StatusCount(IncidentStatus.RESOLVED, 2));
        assertThat(response.byCategory()).containsExactly(new IndicatorsResponse.CategoryCount(1L, 2),
                new IndicatorsResponse.CategoryCount(2L, 2), new IndicatorsResponse.CategoryCount(null, 1));
        assertThat(response.byPriority()).containsExactly(
                new IndicatorsResponse.PriorityCount(IncidentPriority.HIGH, 1),
                new IndicatorsResponse.PriorityCount(null, 4));
        assertThat(response.dataAsOf()).isNotNull();
    }

    @Test
    void anIncidentInTwoDistricts_countsOnceInTotalsAndOnceInEachDistrict() {
        IndicatorsResponse response = query(null, null, null);

        assertThat(response.byDistrict()).containsExactly(new IndicatorsResponse.DistrictCount("centro", 2),
                new IndicatorsResponse.DistrictCount("este", 1), new IndicatorsResponse.DistrictCount(null, 3));
        assertThat(response.byDistrict().stream().mapToLong(IndicatorsResponse.DistrictCount::count).sum())
                .isGreaterThan(response.totals().incidents());

        IndicatorsResponse east = query("este", null, null);
        assertThat(east.totals().incidents()).isEqualTo(1);
        assertThat(east.byDistrict()).containsExactly(new IndicatorsResponse.DistrictCount("centro", 1),
                new IndicatorsResponse.DistrictCount("este", 1));
    }

    @Test
    void resolutionTime_isTheMedianAndP90OfTheFirstResolutionInHours() {
        IndicatorsResponse.ResolutionTime time = query(null, null, null).resolutionTime();

        assertThat(time.sampleSize()).isEqualTo(2);
        assertThat(time.medianHours()).isCloseTo(20.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(time.p90Hours()).isCloseTo(28.0, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void weeklySeries_countsCreatedAndFirstResolvedPerWeek() {
        List<IndicatorsResponse.WeekPoint> series = query(null, null, IndicatorSeries.WEEK).series();

        assertThat(series).containsExactly(
                new IndicatorsResponse.WeekPoint(LocalDate.of(2019, 3, 4), 2, 1),
                new IndicatorsResponse.WeekPoint(LocalDate.of(2019, 3, 11), 3, 1));
    }

    @Test
    void twoTechnicians_eachCountsOnlyWhatLifecycleAssignsNowToTheirDepartment() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));

        // C se reasignó de 4 a 5 en lifecycle y el evento aún no ha llegado: la tabla sigue diciendo 4
        when(currentUserService.currentUserId()).thenReturn(41L);
        when(userDirectory.departmentIdsOf(41L)).thenReturn(Set.of(4L));
        IndicatorsResponse first = query(null, null, null);
        assertThat(first.totals().incidents()).isEqualTo(2);
        assertThat(first.resolutionTime().sampleSize()).isEqualTo(1);
        assertThat(first.scope().departmentScoped()).isTrue();

        when(currentUserService.currentUserId()).thenReturn(51L);
        when(userDirectory.departmentIdsOf(51L)).thenReturn(Set.of(5L));
        IndicatorsResponse second = query(null, null, null);
        assertThat(second.totals().incidents()).isEqualTo(1);
        assertThat(second.byStatus()).containsExactly(new IndicatorsResponse.StatusCount(IncidentStatus.RESOLVED, 1));
    }

    @Test
    void technicianWithoutDepartments_getsZeros() {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.TECHNICIAN));
        when(currentUserService.currentUserId()).thenReturn(61L);
        when(userDirectory.departmentIdsOf(61L)).thenReturn(Set.of());

        IndicatorsResponse response = query(null, null, null);

        assertThat(response.totals().incidents()).isZero();
        assertThat(response.byDistrict()).isEmpty();
    }
}
