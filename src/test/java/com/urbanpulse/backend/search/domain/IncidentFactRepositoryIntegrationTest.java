package com.urbanpulse.backend.search.domain;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentFactRepositoryIntegrationTest {

    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(900_000);
    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    private IncidentFactWriter writer;

    @Autowired
    private IncidentFactRepository repository;

    @Test
    void created_newIncident_startsReportedWithCategoryAndOneReport() {
        long id = NEXT_INCIDENT.incrementAndGet();

        writer.created(id, 7L, T0);

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getCategoryId()).isEqualTo(7L);
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(fact.getCreatedAt()).isEqualTo(T0);
        assertThat(fact.getReportCount()).isEqualTo(1);
        assertThat(fact.getPriority()).isNull();
    }

    @Test
    void status_olderEventAfterNewer_keepsTheNewer() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.status(id, IncidentStatus.IN_PROGRESS, T0.plusSeconds(120));
        writer.status(id, IncidentStatus.VALIDATED, T0.plusSeconds(60));

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(fact.getStatusAt()).isEqualTo(T0.plusSeconds(120));
    }

    @Test
    void status_repeatedEvent_isIdempotent() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.status(id, IncidentStatus.RESOLVED, T0.plusSeconds(60));
        writer.status(id, IncidentStatus.RESOLVED, T0.plusSeconds(60));

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(fact.getFirstResolvedAt()).isEqualTo(T0.plusSeconds(60));
    }

    @Test
    void status_beforeCreated_leavesPartialRowThatCreatedCompletesWithoutOverwriting() {
        long id = NEXT_INCIDENT.incrementAndGet();

        writer.status(id, IncidentStatus.VALIDATED, T0.plusSeconds(60));
        writer.created(id, 3L, T0);

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(fact.getCategoryId()).isEqualTo(3L);
        assertThat(fact.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void firstResolvedAt_keepsTheEarliestResolutionAfterReopening() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.status(id, IncidentStatus.RESOLVED, T0.plusSeconds(600));
        writer.status(id, IncidentStatus.REOPENED, T0.plusSeconds(700));
        writer.status(id, IncidentStatus.RESOLVED, T0.plusSeconds(800));
        writer.resolutionDates(id, T0.plusSeconds(500), null);

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getFirstResolvedAt()).isEqualTo(T0.plusSeconds(500));
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void closed_recordsClosedAt() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.status(id, IncidentStatus.CLOSED, T0.plusSeconds(900));

        assertThat(repository.findById(id).orElseThrow().getClosedAt()).isEqualTo(T0.plusSeconds(900));
    }

    @Test
    void priorityAndDepartment_applyOnlyNewerValues() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.priority(id, IncidentPriority.HIGH, T0.plusSeconds(60));
        writer.priority(id, IncidentPriority.LOW, T0.plusSeconds(30));
        writer.department(id, 4L, T0.plusSeconds(90));
        writer.department(id, 2L, T0.plusSeconds(10));

        IncidentFact fact = repository.findById(id).orElseThrow();
        assertThat(fact.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(fact.getDepartmentId()).isEqualTo(4L);
    }

    @Test
    void department_newerUnassignment_clearsTheDepartment() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.department(id, 4L, T0.plusSeconds(60));
        writer.department(id, null, T0.plusSeconds(120));

        assertThat(repository.findById(id).orElseThrow().getDepartmentId()).isNull();
    }

    @Test
    void districts_newerSetReplacesOlderAndOlderSetIsIgnored() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.districts(id, List.of("centro", "este"), T0.plusSeconds(60));
        writer.districts(id, List.of("teatinos"), T0.plusSeconds(120));
        writer.districts(id, List.of("churriana"), T0.plusSeconds(90));

        assertThat(repository.districtsOf(id)).containsExactly("teatinos");
    }

    @Test
    void districts_emptySetAndDuplicates_areStoredAsGiven() {
        long id = NEXT_INCIDENT.incrementAndGet();
        writer.created(id, 1L, T0);

        writer.districts(id, List.of("centro", "centro", "este"), T0.plusSeconds(60));
        assertThat(repository.districtsOf(id)).containsExactly("centro", "este");

        writer.districts(id, List.of(), T0.plusSeconds(120));
        assertThat(repository.districtsOf(id)).isEmpty();
    }
}
