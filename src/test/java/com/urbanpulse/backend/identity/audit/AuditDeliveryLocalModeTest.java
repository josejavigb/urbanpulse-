package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Sin urbanpulse.audit.mode, que vale local, no se envía nada (spec lifecycle/022, criterio 6). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditDeliveryLocalModeTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AuditLogRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void localMode_storesInAuditLogsAndLeavesNothingPending() {
        // given
        AuditableAction event = AuditableAction.of(null, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L, null, Instant.now());

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));

        // then
        assertThat(context.getBeansOfType(AuditDeliveryListener.class)).isEmpty();
        await().atMost(Duration.ofSeconds(10)).until(() ->
                repository.count((root, query, cb) -> cb.equal(root.get("eventId"), event.eventId())) == 1
                        && publications(event) == 0);
    }

    private int publications(AuditableAction event) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ?
                """, Integer.class, AuditableAction.class.getName(), event.eventId().toString());
    }
}
