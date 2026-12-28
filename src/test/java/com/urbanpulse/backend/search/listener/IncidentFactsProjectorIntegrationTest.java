package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentPriorityChanged;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.search.domain.IncidentFact;
import com.urbanpulse.backend.search.domain.IncidentFactRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * El proyector real contra la base de datos (spec search/012, criterio 17). Se le pasan los eventos directamente, sin
 * publicarlos: publicados, también los escucharían los demás módulos con incidencias que no existen. Cada llamada se
 * ejecuta en su propio hilo y transacción, así que el orden de llegada tampoco está garantizado, como en producción.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentFactsProjectorIntegrationTest {

    private static final AtomicLong NEXT_INCIDENT = new AtomicLong(950_000);
    private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    private IncidentFactsProjector projector;

    @Autowired
    private IncidentFactRepository repository;

    private void publish(Object event) {
        if (event instanceof IncidentCreated e) {
            projector.on(e);
        } else if (event instanceof IncidentStatusChanged e) {
            projector.on(e);
        } else if (event instanceof IncidentPriorityChanged e) {
            projector.on(e);
        } else if (event instanceof IncidentAssigned e) {
            projector.on(e);
        } else {
            throw new IllegalArgumentException(event.toString());
        }
    }

    private List<Object> lifeOf(long id) {
        return List.of(
                new IncidentCreated(id, 36.72, -4.42, T0, UUID.randomUUID(), 3L),
                new IncidentStatusChanged(id, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, 1L, T0.plusSeconds(60)),
                new IncidentPriorityChanged(id, null, IncidentPriority.HIGH, 1L, T0.plusSeconds(90)),
                new IncidentAssigned(id, 4L, T0.plusSeconds(120), null, null),
                new IncidentStatusChanged(id, IncidentStatus.VALIDATED, IncidentStatus.ASSIGNED, 1L, T0.plusSeconds(120)),
                new IncidentStatusChanged(id, IncidentStatus.ASSIGNED, IncidentStatus.IN_PROGRESS, 2L, T0.plusSeconds(180)),
                new IncidentStatusChanged(id, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, 2L, T0.plusSeconds(240)));
    }

    private void awaitFact(long id, Consumer<IncidentFact> assertions) {
        // Los métodos del proyector son @ApplicationModuleListener, es decir, asíncronos también al llamarlos directamente
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(repository.findById(id)).hasValueSatisfying(assertions));
    }

    private static void assertResolvedRow(IncidentFact fact) {
        assertThat(fact.getCategoryId()).isEqualTo(3L);
        assertThat(fact.getCreatedAt()).isEqualTo(T0);
        assertThat(fact.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(fact.getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(fact.getDepartmentId()).isEqualTo(4L);
        assertThat(fact.getFirstResolvedAt()).isEqualTo(T0.plusSeconds(240));
        assertThat(fact.getLastEventAt()).isEqualTo(T0.plusSeconds(240));
    }

    @Test
    void eventsInOrder_buildTheRow() {
        long id = NEXT_INCIDENT.incrementAndGet();

        lifeOf(id).forEach(this::publish);

        awaitFact(id, IncidentFactsProjectorIntegrationTest::assertResolvedRow);
    }

    @Test
    void eventsReversedAndRepeated_leaveTheSameRow() {
        long id = NEXT_INCIDENT.incrementAndGet();
        List<Object> events = new ArrayList<>(lifeOf(id));
        Collections.reverse(events);

        events.forEach(this::publish);
        events.forEach(this::publish);

        awaitFact(id, IncidentFactsProjectorIntegrationTest::assertResolvedRow);
    }

    @Test
    void anEventBeforeIncidentCreated_leavesAPartialRowThatCreatedCompletes() {
        long id = NEXT_INCIDENT.incrementAndGet();

        publish(new IncidentPriorityChanged(id, null, IncidentPriority.LOW, 1L, T0.plusSeconds(30)));
        awaitFact(id, fact -> {
            assertThat(fact.getPriority()).isEqualTo(IncidentPriority.LOW);
            assertThat(fact.getCreatedAt()).isNull();
        });

        publish(new IncidentCreated(id, 36.72, -4.42, T0, UUID.randomUUID(), 3L));
        awaitFact(id, fact -> {
            assertThat(fact.getCreatedAt()).isEqualTo(T0);
            assertThat(fact.getStatus()).isEqualTo(IncidentStatus.REPORTED);
            assertThat(fact.getPriority()).isEqualTo(IncidentPriority.LOW);
        });
    }

    @Test
    void rejectingAnAssignedIncident_keepsItsDepartment() {
        // given (spec lifecycle/027, criterio 23): asignada al departamento 4
        long id = NEXT_INCIDENT.incrementAndGet();
        lifeOf(id).subList(0, 5).forEach(this::publish);

        // when
        publish(new IncidentStatusChanged(id, IncidentStatus.ASSIGNED, IncidentStatus.REJECTED, 1L, T0.plusSeconds(180)));

        // then
        awaitFact(id, fact -> {
            assertThat(fact.getStatus()).isEqualTo(IncidentStatus.REJECTED);
            assertThat(fact.getDepartmentId()).isEqualTo(4L);
        });
    }

    @Test
    void returningAnIncidentInProgress_leavesItAssignedToTheSameDepartment() {
        // given (spec lifecycle/027, criterio 23): empezada por un técnico del departamento 4
        long id = NEXT_INCIDENT.incrementAndGet();
        lifeOf(id).subList(0, 6).forEach(this::publish);

        // when
        publish(new IncidentStatusChanged(id, IncidentStatus.IN_PROGRESS, IncidentStatus.ASSIGNED, 2L, T0.plusSeconds(240)));

        // then
        awaitFact(id, fact -> {
            assertThat(fact.getLastEventAt()).isEqualTo(T0.plusSeconds(240));
            assertThat(fact.getStatus()).isEqualTo(IncidentStatus.ASSIGNED);
            assertThat(fact.getDepartmentId()).isEqualTo(4L);
        });
    }

    @Test
    void automaticClosureWithoutActor_isApplied() {
        long id = NEXT_INCIDENT.incrementAndGet();
        publish(new IncidentCreated(id, 36.72, -4.42, T0, UUID.randomUUID(), 3L));

        publish(new IncidentStatusChanged(id, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, null, T0.plusSeconds(600)));

        awaitFact(id, fact -> {
            assertThat(fact.getStatus()).isEqualTo(IncidentStatus.CLOSED);
            assertThat(fact.getClosedAt()).isEqualTo(T0.plusSeconds(600));
        });
    }
}
