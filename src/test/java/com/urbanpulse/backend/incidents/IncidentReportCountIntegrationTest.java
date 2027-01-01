package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentMapQueryIntegrationTest.SqlCapture;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.when;

/**
 * Reportes vigentes de varias incidencias a la vez, con uniones y separaciones reales (spec incidents/020). Sin
 * @Transactional en la clase: cada llamada confirma su transacción. Cada test usa su propio punto del mapa.
 */
@SpringBootTest(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.urbanpulse.backend.incidents.IncidentMapQueryIntegrationTest$SqlCapture"})
@Import(TestcontainersConfiguration.class)
class IncidentReportCountIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(7_900_000);
    private static final IncidentSearchCriteria ALL = new IncidentSearchCriteria(
            EnumSet.allOf(IncidentStatus.class), null, null, null, null);

    private final long operator = NEXT_USER.incrementAndGet();
    private final double latitude = 36.61 + (operator % 1_000) / 10_000.0;

    @MockitoBean private CurrentUserService currentUserService;
    @Autowired private IncidentService service;

    @Test
    void reportCounts_followMergeAndSplit() {
        // given: dos incidencias con un reporte cada una (criterio 1)
        long a = reported();
        long b = reported();
        as(operator, Role.OPERATOR);
        assertThat(service.reportCountsOf(List.of(a, b))).isEqualTo(Map.of(a, 1, b, 1));
        assertThat(mapPoints()).containsExactly(tuple(a, 1), tuple(b, 1));

        // when: B se une en A (criterio 2)
        service.merge(a, b, "misma farola", UUID.randomUUID());

        // then: cuenta los dos, igual que el detalle, y la absorbida no tiene reportes ni sale
        assertThat(service.reportCountsOf(List.of(a, b))).isEqualTo(Map.of(a, 2));
        assertThat(service.findForCurrentUser(a).reportCount()).isEqualTo(2);
        assertThat(mapPoints()).containsExactly(tuple(a, 2));

        // when: el reporte de B se separa (criterio 3)
        long separated = service.split(a, b, "no es la misma", UUID.randomUUID()).newIncidentId();

        // then
        assertThat(service.reportCountsOf(List.of(a, separated))).isEqualTo(Map.of(a, 1, separated, 1));
        assertThat(mapPoints()).containsExactlyInAnyOrder(tuple(a, 1), tuple(separated, 1));
    }

    @Test
    void reportCountsOf_severalIncidents_usesOneGroupedQueryAndNoneWithoutIds() {
        // given
        List<Long> ids = List.of(reported(), reported(), reported());

        // when / then
        assertThat(queriesOf(() -> service.reportCountsOf(ids))).singleElement()
                .satisfies(sql -> assertThat(sql).contains("from reports", "in (?,?,?)", "group by"));
        assertThat(queriesOf(() -> service.reportCountsOf(List.of()))).isEmpty();
    }

    @Test
    void searchForStaff_doesNotReadReports() {
        // given: es lo que usa el relleno del panel (criterio 7)
        reported();

        // when / then
        assertThat(queriesOf(() -> service.searchForStaff(ALL, IncidentSearchOrder.OLDEST, null, 100)))
                .singleElement().satisfies(sql -> assertThat(sql).doesNotContain("reports"));
    }

    private static List<String> queriesOf(Runnable call) {
        SqlCapture.QUERIES.set(new ArrayList<>());
        try {
            call.run();
            return List.copyOf(SqlCapture.QUERIES.get());
        } finally {
            SqlCapture.QUERIES.remove();
        }
    }

    private List<org.assertj.core.groups.Tuple> mapPoints() {
        var bounds = new GeoBoundingBox(latitude - 0.00001, latitude + 0.00001, -4.61, -4.59);
        return service.findForMap(new IncidentMapCriteria(bounds, ALL, 10)).items().stream()
                .map(point -> tuple(point.id(), point.reportCount())).toList();
    }

    private long reported() {
        as(NEXT_USER.incrementAndGet(), Role.CITIZEN);
        return service.create(new ReportIncidentCommand("Farola apagada", null, null, latitude, -4.6,
                LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }
}
