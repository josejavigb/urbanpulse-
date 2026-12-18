package com.urbanpulse.backend.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.FailedEventNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.DeliveryUnavailableException;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.FailedEvents;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver.Reply;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Reenvío de un evento fallido por el ADMIN, de punta a punta con un receptor simulado (spec shared/004, criterios 14
 * a 16).
 */
@SpringBootTest(properties = {
        "urbanpulse.delivery.read-timeout=1s",
        "urbanpulse.delivery.total-timeout=3s",
        "urbanpulse.delivery.retry.initial-wait=50ms",
        "urbanpulse.delivery.destinations.admin-test.service-key=clave-de-prueba"})
@Import(TestcontainersConfiguration.class)
class FailedEventAdminIntegrationTest {

    private static final long ADMIN = 31_001L;
    private static final FakeReceiver RECEIVER = start();

    @DynamicPropertySource
    static void receiverUrl(DynamicPropertyRegistry registry) {
        registry.add("urbanpulse.delivery.destinations.admin-test.url", RECEIVER::url);
    }

    @AfterAll
    static void stop() {
        RECEIVER.close();
    }

    @MockitoBean
    private CurrentUserService currentUser;

    @Autowired
    private FailedEventAdminService service;

    @Autowired
    private FailedEvents failedEvents;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void asAdmin() {
        when(currentUser.currentUserId()).thenReturn(ADMIN);
        circuitBreakers.circuitBreaker("delivery-admin-test").reset();
    }

    @Test
    void resend_accepted_deletesTheRowAndIsAudited() {
        // given
        EventEnvelope envelope = failed(400);
        RECEIVER.replyAlways(Reply.status(201));

        // when: criterio 14
        DeliveryResult result = service.resend("admin-test", envelope.eventId());

        // then
        assertThat(result).isEqualTo(new DeliveryResult(true, 201));
        assertThat(failedEvents.envelopeOf("admin-test", envelope.eventId())).isEmpty();
        verify(currentUser).requireAnyRole(Role.ADMIN);
        // criterio 15: auditado, sin el sobre
        await().atMost(Duration.ofSeconds(10)).until(() -> resentAudits(envelope.eventId()) == 1);
        assertThat(jdbc.queryForObject("select detail from audit_logs where action = 'FAILED_EVENT_RESENT'"
                + " and detail like ?", String.class, "%" + envelope.eventId() + "%"))
                .contains("destino=admin-test", "entregado (201)").doesNotContain("Validada");
    }

    @Test
    void resend_rejectedAgain_updatesTheCodeAndIsAudited() {
        // given
        EventEnvelope envelope = failed(400);
        RECEIVER.replyAlways(Reply.status(422));

        // when
        DeliveryResult result = service.resend("admin-test", envelope.eventId());

        // then
        assertThat(result).isEqualTo(new DeliveryResult(false, 422));
        assertThat(jdbc.queryForObject("select status_code from failed_events where event_id = ?", Integer.class,
                envelope.eventId())).isEqualTo(422);
        await().atMost(Duration.ofSeconds(10)).until(() -> resentAudits(envelope.eventId()) == 1);
    }

    @Test
    void resend_unavailable_throwsAndChangesNothing() throws InterruptedException {
        // given
        EventEnvelope envelope = failed(400);
        Instant failedAt = failedAt(envelope.eventId());
        RECEIVER.replyAlways(Reply.status(503));

        // when / then: criterio 14
        assertThatThrownBy(() -> service.resend("admin-test", envelope.eventId()))
                .isInstanceOf(DeliveryUnavailableException.class);
        assertThat(jdbc.queryForObject("select status_code from failed_events where event_id = ?", Integer.class,
                envelope.eventId())).isEqualTo(400);
        assertThat(failedAt(envelope.eventId())).isEqualTo(failedAt);
        Thread.sleep(500);
        assertThat(resentAudits(envelope.eventId())).isZero();
    }

    @Test
    void resend_unknownEvent_throwsNotFound() {
        // criterio 16
        assertThatThrownBy(() -> service.resend("admin-test", UUID.randomUUID()))
                .isInstanceOf(FailedEventNotFoundException.class);
    }

    @Test
    void resendAndList_withoutTheAdminRole_areForbidden() {
        // given: criterio 16, por ejemplo un AUDITOR
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);
        EventEnvelope envelope = failed(400);

        // when / then
        assertThatThrownBy(() -> service.resend("admin-test", envelope.eventId()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.page(null, 20)).isInstanceOf(ForbiddenException.class);
        assertThat(failedEvents.envelopeOf("admin-test", envelope.eventId())).isPresent();
    }

    private EventEnvelope failed(int status) {
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), "INCIDENT_VALIDATED", 1,
                Instant.parse("2026-12-15T10:00:00Z"), UUID.randomUUID(), null, Map.of("detail", "Validada"));
        failedEvents.record("admin-test", envelope, status);
        return envelope;
    }

    private Instant failedAt(UUID eventId) {
        return jdbc.queryForObject("select failed_at from failed_events where event_id = ?", java.sql.Timestamp.class,
                eventId).toInstant();
    }

    private int resentAudits(UUID eventId) {
        return jdbc.queryForObject("select count(*) from audit_logs where action = 'FAILED_EVENT_RESENT'"
                + " and detail like ?", Integer.class, "%" + eventId + "%");
    }

    private static FakeReceiver start() {
        try {
            return new FakeReceiver();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
