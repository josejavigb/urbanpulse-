package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * El listener guarda cada evento después del commit, nada si la acción se deshace, y una sola vez aunque llegue dos
 * (spec identity/008, criterios 1 a 3). Es asíncrono: se espera con Awaitility. Sin @Transactional, porque el
 * listener solo recibe el evento cuando la transacción se confirma; las filas se quedan (la tabla no admite DELETE) y
 * cada test busca solo las suyas, por eventId.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditLogListenerIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AuditLogRepository repository;

    @Autowired
    private AuditLogListener listener;

    @Test
    void publish_inCommittedTransaction_storesTheEntry() {
        // given
        AuditableAction event = AuditableAction.of(7L, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L,
                "Nombre: 'Movilidad' → 'Tráfico'", Instant.parse("2026-10-28T10:00:00Z"));

        // when: criterio 1
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> findByEventId(event.eventId()).isPresent());
        AuditLog entry = findByEventId(event.eventId()).orElseThrow();
        assertThat(entry.getActorId()).isEqualTo(7L);
        assertThat(entry.getAction()).isEqualTo("DEPARTMENT_UPDATED");
        assertThat(entry.getResourceType()).isEqualTo("DEPARTMENT");
        assertThat(entry.getResourceId()).isEqualTo(4L);
        assertThat(entry.getDetail()).isEqualTo("Nombre: 'Movilidad' → 'Tráfico'");
        assertThat(entry.getOccurredAt()).isEqualTo(Instant.parse("2026-10-28T10:00:00Z"));
        assertThat(entry.getIncidentUuid()).isNull();
        assertThat(entry.getFromStatus()).isNull();
        assertThat(entry.getToStatus()).isNull();
        assertThat(entry.getRelatedIncidentUuid()).isNull();
    }

    @Test
    void publish_withRelatedIncident_storesIt() {
        // given: spec lifecycle/030, criterio 2
        UUID absorbed = UUID.randomUUID();
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_MERGED", "INCIDENT", 12L, null,
                Instant.parse("2027-01-04T15:00:00Z")).withIncident(UUID.randomUUID()).withRelatedIncident(absorbed);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> findByEventId(event.eventId()).isPresent());
        assertThat(findByEventId(event.eventId()).orElseThrow().getRelatedIncidentUuid()).isEqualTo(absorbed);
    }

    @Test
    void publish_withIncidentAndStatusChange_storesThem() {
        // given: spec shared/005, criterio 5
        UUID incident = UUID.randomUUID();
        AuditableAction event = AuditableAction.of(7L, "INCIDENT_VALIDATED", "INCIDENT", 12L, "Validada",
                Instant.parse("2026-12-15T10:00:00Z")).withIncident(incident).withStatusChange("REPORTED", "VALIDATED");

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> findByEventId(event.eventId()).isPresent());
        AuditLog entry = findByEventId(event.eventId()).orElseThrow();
        assertThat(entry.getIncidentUuid()).isEqualTo(incident);
        assertThat(entry.getFromStatus()).isEqualTo("REPORTED");
        assertThat(entry.getToStatus()).isEqualTo("VALIDATED");
    }

    @Test
    void publish_withNullActorResourceAndDetail_storesTheEntry() {
        // given: una acción del sistema
        AuditableAction event = AuditableAction.of(null, "CATALOG_IMPORTED", "CATALOG", null, null, Instant.now());

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> findByEventId(event.eventId()).isPresent());
        AuditLog entry = findByEventId(event.eventId()).orElseThrow();
        assertThat(entry.getActorId()).isNull();
        assertThat(entry.getResourceId()).isNull();
        assertThat(entry.getDetail()).isNull();
    }

    @Test
    void publish_inRolledBackTransaction_storesNothing() {
        // given
        AuditableAction event = AuditableAction.of(7L, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L, null, Instant.now());

        // when: criterio 2
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            events.publishEvent(event);
            status.setRollbackOnly();
        });

        // then: durante un rato no aparece
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> findByEventId(event.eventId()).isEmpty());
    }

    @Test
    void insertIfAbsent_sameEventTwice_insertsOnceWithoutFailing() {
        // given
        AuditableAction event = AuditableAction.of(7L, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L, null, Instant.now());
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when: criterio 3, síncrono, para que un fallo de la segunda inserción no quede escondido en otro hilo
        Integer first = transaction.execute(status -> repository.insertIfAbsent(AuditLog.from(event)));
        Integer second = transaction.execute(status -> repository.insertIfAbsent(AuditLog.from(event)));

        // then
        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(countByEventId(event.eventId())).isEqualTo(1);
    }

    @Test
    void on_sameEventTwice_storesItOnce() {
        // given
        AuditableAction event = AuditableAction.of(7L, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L, null, Instant.now());

        // when: criterio 3, como si se reenviara tras reiniciar
        listener.on(event);
        listener.on(event);

        // then: llamado a través del proxy, el listener también es asíncrono
        await().atMost(MAX_WAIT).until(() -> countByEventId(event.eventId()) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2))
                .until(() -> countByEventId(event.eventId()) == 1);
    }

    // Por eventId, con el JpaSpecificationExecutor del repositorio: el código de producción no lo necesita
    private Optional<AuditLog> findByEventId(UUID eventId) {
        return repository.findOne((root, query, cb) -> cb.equal(root.get("eventId"), eventId));
    }

    private long countByEventId(UUID eventId) {
        return repository.count((root, query, cb) -> cb.equal(root.get("eventId"), eventId));
    }
}
