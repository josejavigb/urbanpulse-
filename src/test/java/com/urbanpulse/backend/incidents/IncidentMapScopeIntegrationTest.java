package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Ámbito del técnico en el mapa (spec incidents/011, criterio 5): findForMap lee los candidatos por lotes en el orden
 * del mapa, se queda con los visibles y para al reunir limit + 1; truncated = visibles > limit, como el CA7 de
 * search/008. Los candidatos ajenos nunca cuentan. El ámbito lo simula un doble de TechnicianIncidentAccess.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class IncidentMapScopeIntegrationTest {

    private static final AtomicLong NEXT_CATEGORY = new AtomicLong(990_000);
    private static final Instant TIME = Instant.parse("2026-11-10T09:30:00Z");
    private static final long TECHNICIAN = 31L;
    private static final long OTHER_TECHNICIAN = 32L;
    private static final int LIMIT = 3;

    private final long category = NEXT_CATEGORY.incrementAndGet();
    private final GeoBoundingBox bounds = new GeoBoundingBox(36.5, 37, -4.5, -4);
    // Ámbito vigente de cada técnico y tamaño de cada lote que recibe visibleAmong
    private final Map<Long, Set<Long>> scope = new HashMap<>();
    private final List<Integer> batchSizes = new ArrayList<>();
    private int nextSecond;

    @Autowired private IncidentService service;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private CurrentUserService currentUserService;
    @MockitoBean private TechnicianIncidentAccess access;

    @BeforeEach
    void technicianWithSimulatedScope() {
        as(TECHNICIAN, Role.TECHNICIAN);
        when(access.visibleAmong(any(), anyCollection())).thenAnswer(invocation -> {
            Long technicianId = invocation.getArgument(0);
            Collection<Long> ids = invocation.getArgument(1);
            batchSizes.add(ids.size());
            Set<Long> visible = scope.getOrDefault(technicianId, Set.of());
            return ids.stream().filter(visible::contains).collect(Collectors.toSet());
        });
    }

    @Test
    void findForMap_noVisible_returnsEmptyAndNotTruncatedAfterReadingAllBatches() {
        // given: 10 candidatos ajenos, en lotes de 4
        points(10);

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then
        assertThat(result.items()).isEmpty();
        assertThat(result.truncated()).isFalse();
        assertThat(batchSizes).containsExactly(4, 4, 2);
    }

    @Test
    void findForMap_fewerVisibleThanLimit_returnsAllInMapOrderAndNotTruncated() {
        // given: 2 visibles entre 12, en lotes distintos
        List<Long> points = points(12);
        see(TECHNICIAN, points.get(1), points.get(7));

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then
        assertThat(ids(result)).containsExactly(points.get(1), points.get(7));
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_exactlyLimitVisible_returnsThemAndNotTruncated() {
        // given: 3 visibles (= limit) entre 12
        List<Long> points = points(12);
        see(TECHNICIAN, points.get(0), points.get(6), points.get(11));

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then
        assertThat(ids(result)).containsExactly(points.get(0), points.get(6), points.get(11));
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_limitPlusOneVisible_returnsFirstLimitAndTruncated() {
        // given: 4 visibles entre 15, repartidos en varios lotes
        List<Long> points = points(15);
        see(TECHNICIAN, points.get(2), points.get(5), points.get(8), points.get(11));

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then: para en cuanto reúne la cuarta visible, sin leer el último lote
        assertThat(ids(result)).containsExactly(points.get(2), points.get(5), points.get(8));
        assertThat(result.truncated()).isTrue();
        assertThat(batchSizes).containsExactly(4, 4, 4);
    }

    @Test
    void findForMap_visibleOnlyInLateBatches_areFoundWithExactTruncation() {
        // given: 12 ajenos delante; detrás, 2 visibles para un técnico y 4 para el otro
        points(12);
        List<Long> late = points(6);
        see(TECHNICIAN, late.get(0), late.get(1));
        see(OTHER_TECHNICIAN, late.get(2), late.get(3), late.get(4), late.get(5));

        // when
        var few = service.findForMap(criteria(LIMIT));
        as(OTHER_TECHNICIAN, Role.TECHNICIAN);
        var many = service.findForMap(criteria(LIMIT));

        // then
        assertThat(ids(few)).containsExactly(late.get(0), late.get(1));
        assertThat(few.truncated()).isFalse();
        assertThat(ids(many)).containsExactly(late.get(2), late.get(3), late.get(4));
        assertThat(many.truncated()).isTrue();
    }

    @Test
    void findForMap_visibleOutsideAreaOrFilters_isNotReturned() {
        // given: del ámbito del técnico, uno dentro, uno fuera del área y otro con un estado filtrado
        long inside = insert(36.7, -4.4, "REPORTED");
        long outside = insert(37.5, -4.4, "REPORTED");
        long filteredOut = insert(36.7, -4.4, "CLOSED");
        see(TECHNICIAN, inside, outside, filteredOut);
        var openOnly = new IncidentMapCriteria(bounds, new IncidentSearchCriteria(
                EnumSet.of(IncidentStatus.REPORTED), category, null, null, null), LIMIT);

        // when
        var result = service.findForMap(openOnly);

        // then
        assertThat(ids(result)).containsExactly(inside);
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_twoTechniciansSameAreaAndFilters_eachGetsOnlyTheirScope() {
        // given
        List<Long> points = points(8);
        see(TECHNICIAN, points.get(0), points.get(5));
        see(OTHER_TECHNICIAN, points.get(3));

        // when
        var first = service.findForMap(criteria(LIMIT));
        as(OTHER_TECHNICIAN, Role.TECHNICIAN);
        var second = service.findForMap(criteria(LIMIT));

        // then
        assertThat(ids(first)).containsExactly(points.get(0), points.get(5));
        assertThat(ids(second)).containsExactly(points.get(3));
    }

    @Test
    void findForMap_afterReassignment_previousTechnicianLosesPointAndNewOneGetsIt() {
        // given: el punto es del primer técnico
        List<Long> points = points(5);
        long reassigned = points.get(2);
        see(TECHNICIAN, reassigned);
        assertThat(ids(service.findForMap(criteria(LIMIT)))).containsExactly(reassigned);

        // when: se confirma la reasignación al otro ámbito
        scope.put(TECHNICIAN, Set.of());
        see(OTHER_TECHNICIAN, reassigned);
        var previous = service.findForMap(criteria(LIMIT));
        as(OTHER_TECHNICIAN, Role.TECHNICIAN);
        var current = service.findForMap(criteria(LIMIT));

        // then
        assertThat(previous.items()).isEmpty();
        assertThat(ids(current)).containsExactly(reassigned);
    }

    @Test
    void findForMap_withMaximumLimit_sendsAtMost1001IdsPerCallAndStopsAtLimitPlusOne() {
        // given: 2.500 candidatos; primero todos ajenos y después todos visibles
        List<Long> points = points(2_500);

        // when: sin visibles recorre todos los lotes, ninguno de más de 1.001 ids
        var none = service.findForMap(criteria(IncidentMapCriteria.MAX_LIMIT));
        List<Integer> sizesWithoutVisible = List.copyOf(batchSizes);
        batchSizes.clear();
        see(TECHNICIAN, points.toArray(Long[]::new));
        var all = service.findForMap(criteria(IncidentMapCriteria.MAX_LIMIT));

        // then: con todos visibles basta el primer lote
        assertThat(none.items()).isEmpty();
        assertThat(sizesWithoutVisible).containsExactly(1001, 1001, 498)
                .allSatisfy(size -> assertThat(size).isLessThanOrEqualTo(TechnicianIncidentAccess.MAX_IDS_PER_CALL));
        assertThat(all.items()).hasSize(IncidentMapCriteria.MAX_LIMIT);
        assertThat(all.truncated()).isTrue();
        assertThat(batchSizes).containsExactly(1001);
    }

    @Test
    @org.junit.jupiter.api.Tag("regression")
    void findForMap_priorityLoweredBetweenBatches_returnsEachPointOnce() {
        // given: visibles el primero y el noveno de 10, en lotes de 4. Mientras se filtra el primer lote, el primer
        // punto baja a prioridad nula y pasa detrás del cursor, así que el último lote lo vuelve a leer
        List<Long> points = points(10);
        see(TECHNICIAN, points.get(0), points.get(8));
        // doAnswer: when(...) ejecutaría la respuesta anterior al registrarla y contaría un lote de más
        doAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(1);
            if (batchSizes.isEmpty()) {
                jdbc.update("update incidents set priority = null where id = ?", points.get(0));
            }
            batchSizes.add(ids.size());
            return ids.stream().filter(scope.get(TECHNICIAN)::contains).collect(Collectors.toSet());
        }).when(access).visibleAmong(any(), anyCollection());

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then: cada punto una vez, y el repetido no cuenta para truncated
        assertThat(ids(result)).containsExactly(points.get(0), points.get(8));
        assertThat(result.truncated()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "ADMIN"})
    void findForMap_operatorOrAdmin_neverAsksScopeAndKeepsOneLimitedRead(Role role) {
        // given
        List<Long> points = points(5);
        as(40L, role);

        // when
        var result = service.findForMap(criteria(LIMIT));

        // then
        assertThat(ids(result)).containsExactly(points.get(0), points.get(1), points.get(2));
        assertThat(result.truncated()).isTrue();
        verifyNoInteractions(access);
    }

    private void as(long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private void see(long technicianId, Long... incidentIds) {
        scope.computeIfAbsent(technicianId, id -> new HashSet<>()).addAll(List.of(incidentIds));
    }

    private IncidentMapCriteria criteria(int limit) {
        return new IncidentMapCriteria(bounds, new IncidentSearchCriteria(
                EnumSet.allOf(IncidentStatus.class), category, null, null, null), limit);
    }

    private static List<Long> ids(IncidentMapResult result) {
        return result.items().stream().map(IncidentMapCandidate::id).toList();
    }

    // Puntos dentro del área con la misma prioridad y fechas crecientes: el orden del mapa es el de inserción
    private List<Long> points(int count) {
        int first = nextSecond;
        nextSecond += count;
        List<Object[]> rows = IntStream.range(first, first + count).mapToObj(second -> new Object[]{
                category, Timestamp.from(TIME.plusSeconds(second)), Timestamp.from(TIME.plusSeconds(second))}).toList();
        jdbc.batchUpdate("""
                insert into incidents (reporter_id,title,category_id,latitude,longitude,location_source,status,priority,created_at,updated_at)
                values (990000,'Punto',?,36.7,-4.4,'MAP','REPORTED','HIGH',?,?)""", rows);
        return jdbc.queryForList("""
                select id from incidents where category_id = ? and created_at >= ? and created_at < ?
                order by created_at, id""", Long.class, category,
                Timestamp.from(TIME.plusSeconds(first)), Timestamp.from(TIME.plusSeconds(first + count)));
    }

    private long insert(double lat, double lon, String status) {
        Instant createdAt = TIME.plusSeconds(nextSecond++);
        return jdbc.queryForObject("""
                insert into incidents (reporter_id,title,category_id,latitude,longitude,location_source,status,priority,created_at,updated_at)
                values (990000,'Punto',?,?,?,'MAP',?,'HIGH',?,?) returning id""", Long.class,
                category, lat, lon, status, Timestamp.from(createdAt), Timestamp.from(createdAt));
    }
}
