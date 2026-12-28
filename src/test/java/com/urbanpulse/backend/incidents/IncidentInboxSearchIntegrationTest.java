package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentInboxSearchIntegrationTest {

    private static final AtomicLong NEXT_REPORTER = new AtomicLong(900_000);
    private static final Instant BASE_TIME = Instant.parse("2026-10-01T10:00:00Z");

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    private long reporterId;

    @AfterEach
    void cleanUp() {
        if (reporterId != 0) {
            jdbc.update("delete from incidents where reporter_id = ?", reporterId);
        }
    }

    @Test
    void searchForStaff_ordersByPriorityThenOldestAndPaginatesByCursor() {
        reporterId = NEXT_REPORTER.getAndIncrement();
        long urgentFirst = insert("urgent-first", IncidentStatus.REPORTED, 11L, IncidentPriority.URGENT,
                BASE_TIME);
        long urgentSecond = insert("urgent-second", IncidentStatus.REPORTED, 11L, IncidentPriority.URGENT,
                BASE_TIME);
        long high = insert("high", IncidentStatus.REPORTED, 11L, IncidentPriority.HIGH,
                BASE_TIME.minusSeconds(3600));
        long medium = insert("medium", IncidentStatus.REPORTED, 11L, IncidentPriority.MEDIUM, BASE_TIME);
        long low = insert("low", IncidentStatus.REPORTED, 11L, IncidentPriority.LOW, BASE_TIME);
        long noPriority = insert("no-priority", IncidentStatus.REPORTED, 11L, null, BASE_TIME);
        IncidentSearchCriteria criteria = new IncidentSearchCriteria(
                EnumSet.of(IncidentStatus.REPORTED),
                11L,
                BASE_TIME.minusSeconds(3600),
                BASE_TIME.plusSeconds(1),
                null);

        IncidentSearchCandidatePage firstPage = incidentService.searchForStaff(criteria, null, 3);
        IncidentSearchCandidatePage secondPage = incidentService.searchForStaff(
                criteria, firstPage.items().get(2).cursor(), 3);

        assertThat(firstPage.items()).extracting(IncidentSearchCandidate::id)
                .containsExactly(urgentFirst, urgentSecond, high);
        assertThat(firstPage.hasMore()).isTrue();
        assertThat(secondPage.items()).extracting(IncidentSearchCandidate::id)
                .containsExactly(medium, low, noPriority);
        assertThat(secondPage.hasMore()).isFalse();
    }

    @Test
    void searchForStaff_combinedFiltersIncludeLowerDateBoundAndExcludeUpperBound() {
        reporterId = NEXT_REPORTER.getAndIncrement();
        long included = insert("included", IncidentStatus.VALIDATED, 22L, IncidentPriority.HIGH, BASE_TIME);
        insert("before-lower-bound", IncidentStatus.VALIDATED, 22L, IncidentPriority.HIGH,
                BASE_TIME.minusNanos(1_000));
        insert("at-upper-bound", IncidentStatus.VALIDATED, 22L, IncidentPriority.HIGH,
                BASE_TIME.plusSeconds(60));
        insert("wrong-status", IncidentStatus.REPORTED, 22L, IncidentPriority.HIGH, BASE_TIME);
        insert("wrong-category", IncidentStatus.VALIDATED, 23L, IncidentPriority.HIGH, BASE_TIME);
        insert("wrong-priority", IncidentStatus.VALIDATED, 22L, IncidentPriority.LOW, BASE_TIME);

        IncidentSearchCriteria criteria = new IncidentSearchCriteria(
                EnumSet.of(IncidentStatus.VALIDATED),
                22L,
                BASE_TIME,
                BASE_TIME.plusSeconds(60),
                IncidentPriority.HIGH);

        IncidentSearchCandidatePage page = incidentService.searchForStaff(criteria, null, 10);

        assertThat(page.items()).extracting(IncidentSearchCandidate::id).containsExactly(included);
        assertThat(page.hasMore()).isFalse();
    }

    @Test
    void searchForStaff_newestAndOldestOrderByCreationAndIdAcrossPages() {
        reporterId = NEXT_REPORTER.getAndIncrement();
        long oldest = insert("oldest", IncidentStatus.REPORTED, 33L, IncidentPriority.URGENT,
                BASE_TIME.minusSeconds(120));
        long sameTimeFirst = insert("same-time-first", IncidentStatus.REPORTED, 33L, null, BASE_TIME);
        long sameTimeSecond = insert("same-time-second", IncidentStatus.REPORTED, 33L, IncidentPriority.LOW,
                BASE_TIME);
        long newest = insert("newest", IncidentStatus.REPORTED, 33L, IncidentPriority.MEDIUM,
                BASE_TIME.plusSeconds(120));
        IncidentSearchCriteria criteria = new IncidentSearchCriteria(
                EnumSet.of(IncidentStatus.REPORTED), 33L, null, null, null);

        IncidentSearchCandidatePage newestFirst = incidentService.searchForStaff(
                criteria, IncidentSearchOrder.NEWEST, null, 2);
        IncidentSearchCandidatePage newestSecond = incidentService.searchForStaff(
                criteria, IncidentSearchOrder.NEWEST, newestFirst.items().get(1).cursor(), 2);
        IncidentSearchCandidatePage oldestFirst = incidentService.searchForStaff(
                criteria, IncidentSearchOrder.OLDEST, null, 3);
        IncidentSearchCandidatePage oldestSecond = incidentService.searchForStaff(
                criteria, IncidentSearchOrder.OLDEST, oldestFirst.items().get(2).cursor(), 3);

        assertThat(newestFirst.items()).extracting(IncidentSearchCandidate::id)
                .containsExactly(newest, sameTimeSecond);
        assertThat(newestFirst.hasMore()).isTrue();
        assertThat(newestSecond.items()).extracting(IncidentSearchCandidate::id)
                .containsExactly(sameTimeFirst, oldest);
        assertThat(newestSecond.hasMore()).isFalse();
        assertThat(oldestFirst.items()).extracting(IncidentSearchCandidate::id)
                .containsExactly(oldest, sameTimeFirst, sameTimeSecond);
        assertThat(oldestFirst.hasMore()).isTrue();
        assertThat(oldestSecond.items()).extracting(IncidentSearchCandidate::id).containsExactly(newest);
        assertThat(oldestSecond.hasMore()).isFalse();
    }

    @Test
    void searchForStaff_inEveryOrder_leavesOutAbsorbedIncidents() {
        // given: una incidencia absorbida en otra (spec incidents/018)
        reporterId = NEXT_REPORTER.getAndIncrement();
        long survivor = insert("survivor", IncidentStatus.REPORTED, 44L, null, BASE_TIME);
        long absorbed = insert("absorbed", IncidentStatus.REPORTED, 44L, null, BASE_TIME);
        jdbc.update("update incidents set merged_into_id = ? where id = ?", survivor, absorbed);
        IncidentSearchCriteria criteria = new IncidentSearchCriteria(
                EnumSet.of(IncidentStatus.REPORTED), 44L, null, null, null);

        // when / then
        for (IncidentSearchOrder order : IncidentSearchOrder.values()) {
            assertThat(incidentService.searchForStaff(criteria, order, null, 10).items())
                    .as(order.name()).extracting(IncidentSearchCandidate::id).containsExactly(survivor);
        }
    }

    private long insert(String title, IncidentStatus status, Long categoryId, IncidentPriority priority,
                        Instant createdAt) {
        return jdbc.queryForObject("""
                insert into incidents (reporter_id, title, category_id, latitude, longitude, location_source,
                                       status, priority, created_at, updated_at)
                values (?, ?, ?, 36.72, -4.42, 'MAP', ?, ?, ?, ?)
                returning id""",
                Long.class,
                reporterId,
                title,
                categoryId,
                status.name(),
                priority == null ? null : priority.name(),
                Timestamp.from(createdAt),
                Timestamp.from(createdAt));
    }
}
