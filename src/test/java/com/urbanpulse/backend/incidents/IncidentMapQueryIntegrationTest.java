package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.shared.geo.GeoBoundingBox;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.urbanpulse.backend.incidents.IncidentMapQueryIntegrationTest$SqlCapture"})
@Import(TestcontainersConfiguration.class)
@Transactional
class IncidentMapQueryIntegrationTest {
    private static final AtomicLong NEXT_CATEGORY = new AtomicLong(980_000);
    private static final Instant TIME = Instant.parse("2026-11-10T09:30:00Z");
    private final long category = NEXT_CATEGORY.incrementAndGet();
    private final GeoBoundingBox bounds = new GeoBoundingBox(36.5, 37, -4.5, -4);
    @Autowired private IncidentService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IncidentRepository repository;
    // findForMap lee el rol de la sesión (spec 011): estas consultas son las del personal que ve todo el mapa
    @MockitoBean private CurrentUserService currentUserService;

    @BeforeEach
    void asOperator() {
        when(currentUserService.currentUserRoles()).thenReturn(java.util.Set.of(Role.OPERATOR));
    }

    @Test
    void findForMap_boundsAndCombinedFilters_applyBeforeLimit() {
        long included = insert(36.5, -4.5, "HIGH", "VALIDATED", TIME);
        long otherEdge = insert(37, -4, "HIGH", "REPORTED", TIME);
        insert(36.4999, -4.4, "URGENT", "VALIDATED", TIME);
        insert(37.0001, -4.4, "URGENT", "VALIDATED", TIME);
        insert(36.7, -4.5001, "URGENT", "VALIDATED", TIME);
        insert(36.7, -3.9999, "URGENT", "VALIDATED", TIME);
        insert(36.7, -4.4, "LOW", "VALIDATED", TIME);
        insert(36.7, -4.4, "HIGH", "CLOSED", TIME);
        insert(36.7, -4.4, "HIGH", "VALIDATED", TIME.minusSeconds(1));
        insert(36.7, -4.4, "HIGH", "VALIDATED", TIME.plusSeconds(1));
        long wrongCategory = insert(36.7, -4.4, "HIGH", "VALIDATED", TIME);
        jdbc.update("update incidents set category_id = ? where id = ?", category + 100_000, wrongCategory);
        var filters = new IncidentSearchCriteria(EnumSet.of(IncidentStatus.REPORTED, IncidentStatus.VALIDATED),
                category, TIME, TIME.plusSeconds(1), IncidentPriority.HIGH);
        var result = service.findForMap(new IncidentMapCriteria(bounds, filters, 2));
        assertThat(result.items()).extracting(IncidentMapCandidate::id).containsExactly(included, otherEdge);
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_excludedIncidents_areSkippedBeforeLimitAndTruncation() {
        long kept = insert(36.7, -4.4, "URGENT", "VALIDATED", TIME);
        long duplicate = insert(36.7, -4.4, "URGENT", "VALIDATED", TIME.plusSeconds(1));
        long next = insert(36.7, -4.4, "HIGH", "VALIDATED", TIME);
        var base = criteria(2);
        var result = service.findForMap(new IncidentMapCriteria(base.bounds(), base.filters(), 2,
                java.util.Set.of(duplicate)));
        assertThat(result.items()).extracting(IncidentMapCandidate::id).containsExactly(kept, next);
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_prioritiesAndTies_orderNullLastThenOldestAndId() {
        long noPriority = insert(36.7, -4.4, null, "REPORTED", TIME.minusSeconds(100));
        long low = insert(36.7, -4.4, "LOW", "REPORTED", TIME);
        long medium = insert(36.7, -4.4, "MEDIUM", "REPORTED", TIME);
        long high = insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        long urgentNew = insert(36.7, -4.4, "URGENT", "REPORTED", TIME.plusSeconds(1));
        long urgentOld = insert(36.7, -4.4, "URGENT", "REPORTED", TIME);
        long urgentTie = insert(36.7, -4.4, "URGENT", "REPORTED", TIME);
        assertThat(service.findForMap(criteria(1000)).items()).extracting(IncidentMapCandidate::id)
                .containsExactly(urgentOld, urgentTie, urgentNew, high, medium, low, noPriority);
        assertThat(service.findForMap(criteria(2)).items()).extracting(IncidentMapCandidate::id)
                .containsExactly(urgentOld, urgentTie);
    }

    @ParameterizedTest
    @CsvSource({"0,2,false", "1,2,false", "2,2,false", "3,2,true", "2,1,true", "1001,1000,true"})
    void findForMap_countAtBoundary_setsExactTruncation(int count, int limit, boolean truncated) {
        jdbc.batchUpdate("""
                insert into incidents (reporter_id,title,category_id,latitude,longitude,location_source,status,created_at,updated_at)
                values (980000,'Punto',?,36.7,-4.4,'MAP','REPORTED',?,?)""",
                java.util.stream.IntStream.range(0, count).mapToObj(i ->
                        new Object[]{category, Timestamp.from(TIME), Timestamp.from(TIME)}).toList());
        var result = service.findForMap(criteria(limit));
        assertThat(result.items()).hasSize(Math.min(count, limit));
        assertThat(result.truncated()).isEqualTo(truncated);
    }

    @Test
    void findForMap_invalidCoordinates_doNotCountTowardsTruncation() {
        insert(Double.NaN, -4.4, "URGENT", "REPORTED", TIME);
        insert(Double.POSITIVE_INFINITY, -4.4, "URGENT", "REPORTED", TIME);
        insert(100, -4.4, "URGENT", "REPORTED", TIME);
        insert(36.7, Double.NEGATIVE_INFINITY, "URGENT", "REPORTED", TIME);
        long valid = insert(36.7, -4.4, null, "REPORTED", TIME);
        var result = service.findForMap(criteria(1));
        assertThat(result.items()).extracting(IncidentMapCandidate::id).containsExactly(valid);
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void findForMap_sql_isOneLimitedProjectionAndOneGroupedReportCount() {
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        SqlCapture.QUERIES.set(new ArrayList<>());
        try {
            var result = service.findForMap(criteria(2));
            assertThat(result.items()).hasSize(2);
            assertThat(SqlCapture.QUERIES.get()).satisfiesExactly(
                    sql -> assertThat(sql).contains("fetch first ? rows only", "normalized_address")
                            .doesNotContain("count(", "reporter_id", "description"),
                    // Los reportes de los dos puntos devueltos, sin el tercero, que solo marca truncated (spec 020)
                    sql -> assertThat(sql).contains("from reports", "in (?,?)", "group by"));
        } finally {
            SqlCapture.QUERIES.remove();
        }
    }

    @Test
    void findMapCandidates_cursor_continuesInMapOrderWithoutGapsOrRepeats() {
        // given: empates de prioridad y de fecha que caen en el borde de los lotes, y prioridad nula al final
        insert(36.7, -4.4, null, "REPORTED", TIME.minusSeconds(100));
        insert(36.7, -4.4, null, "REPORTED", TIME.minusSeconds(100));
        insert(36.7, -4.4, "LOW", "REPORTED", TIME);
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME);
        insert(36.7, -4.4, "HIGH", "REPORTED", TIME.plusSeconds(1));
        insert(36.7, -4.4, "URGENT", "REPORTED", TIME.plusSeconds(1));
        insert(36.7, -4.4, "URGENT", "REPORTED", TIME);
        insert(36.7, -4.4, "URGENT", "REPORTED", TIME);
        List<Long> inOneRead = service.findForMap(criteria(1000)).items().stream().map(IncidentMapCandidate::id).toList();

        // when: lotes de 2 con el cursor del último de cada lote
        List<Long> paged = new ArrayList<>();
        IncidentMapCandidate after = null;
        List<IncidentMapCandidate> batch;
        do {
            batch = candidatesAfter(after, 2);
            batch.forEach(candidate -> paged.add(candidate.id()));
            after = batch.isEmpty() ? after : batch.get(batch.size() - 1);
        } while (batch.size() == 2);

        // then: el mismo orden que una sola lectura, sin huecos ni repetidos
        assertThat(inOneRead).hasSize(9);
        assertThat(paged).containsExactlyElementsOf(inOneRead);
    }

    @Test
    void findForMap_andOpenWithinDistance_leaveOutAbsorbedIncidents() {
        // given: dos incidencias en el mismo punto, una absorbida en la otra (spec incidents/018)
        long survivor = insert(36.7, -4.4, "HIGH", "VALIDATED", TIME);
        long absorbed = insert(36.7, -4.4, "HIGH", "VALIDATED", TIME);
        jdbc.update("update incidents set merged_into_id = ? where id = ?", survivor, absorbed);

        // when / then
        assertThat(service.findForMap(criteria(10)).items()).extracting(IncidentMapCandidate::id)
                .containsExactly(survivor);
        assertThat(service.findOpenWithinDistance(36.7, -4.4, 10, TIME, -1L))
                .extracting(IncidentProximityCandidate::id).contains(survivor).doesNotContain(absorbed);
    }

    private List<IncidentMapCandidate> candidatesAfter(IncidentMapCandidate after, int size) {
        IncidentSearchCursor cursor = after == null ? null
                : new IncidentSearchCursor(after.priority(), after.createdAt(), after.id());
        return repository.findMapCandidates(bounds, EnumSet.allOf(IncidentStatus.class),
                true, category, false, Instant.EPOCH, false, Instant.EPOCH, false, IncidentPriority.LOW,
                false, java.util.Set.of(0L),
                cursor != null, cursor == null ? 0 : cursor.priorityRank(),
                cursor == null ? Instant.EPOCH : cursor.createdAt(), cursor == null ? 0L : cursor.id(),
                Limit.of(size));
    }

    private IncidentMapCriteria criteria(int limit) {
        return new IncidentMapCriteria(bounds, new IncidentSearchCriteria(
                EnumSet.allOf(IncidentStatus.class), category, null, null, null), limit);
    }

    private long insert(double lat, double lon, String priority, String status, Instant createdAt) {
        return jdbc.queryForObject("""
                insert into incidents (reporter_id,title,category_id,latitude,longitude,location_source,status,priority,created_at,updated_at)
                values (980000,'Punto',?,?,?,'MAP',?,?,?,?) returning id""", Long.class,
                category, lat, lon, status, priority, Timestamp.from(createdAt), Timestamp.from(createdAt));
    }

    public static class SqlCapture implements StatementInspector {
        static final ThreadLocal<List<String>> QUERIES = new ThreadLocal<>();
        @Override public String inspect(String sql) {
            if (QUERIES.get() != null) QUERIES.get().add(sql.toLowerCase(java.util.Locale.ROOT));
            return sql;
        }
    }
}
