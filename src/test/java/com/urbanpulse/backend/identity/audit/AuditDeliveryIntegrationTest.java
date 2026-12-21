package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import com.urbanpulse.backend.shared.delivery.ServiceDeliveryClient;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver;
import com.urbanpulse.backend.shared.delivery.internal.FakeReceiver.Reply;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envío de la auditoría al servicio en modo remote (spec lifecycle/022, criterios 1 a 5, 7 y 8), con un receptor
 * simulado y tiempos cortos. Las filas de audit_logs se quedan: cada test busca las suyas por eventId.
 */
@SpringBootTest(properties = {
        "urbanpulse.audit.mode=remote",
        "urbanpulse.events.resubmit-enabled=true",
        "urbanpulse.events.resubmit-interval=500ms",
        "urbanpulse.events.resubmit-older-than=4s",
        "urbanpulse.delivery.read-timeout=1s",
        "urbanpulse.delivery.total-timeout=3s",
        "urbanpulse.delivery.retry.initial-wait=50ms",
        "urbanpulse.delivery.circuit-breaker.wait-in-open-state=1s",
        "urbanpulse.delivery.destinations.audit.service-key=clave-de-prueba"})
@Import(TestcontainersConfiguration.class)
class AuditDeliveryIntegrationTest {

    private static final Duration MAX_WAIT = Duration.ofSeconds(30);
    private static final FakeReceiver RECEIVER = start();

    @DynamicPropertySource
    static void receiverUrl(DynamicPropertyRegistry registry) {
        registry.add("urbanpulse.delivery.destinations.audit.url", RECEIVER::url);
    }

    @AfterAll
    static void stop() {
        RECEIVER.close();
    }

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuditLogRepository repository;

    @Autowired
    private UserRepository users;

    @Autowired
    private CircuitBreakerRegistry circuitBreakers;

    @MockitoSpyBean
    private ServiceDeliveryClient client;

    @BeforeEach
    void receiverWorksAndTheCircuitIsClosed() {
        RECEIVER.replyAlways(Reply.status(201));
        circuitBreakers.circuitBreaker("delivery-audit").reset();
    }

    @Test
    void committedAction_reachesTheServiceWithTheSameEventIdAndIsStoredInAuditLogs() {
        // given: criterio 1
        AuditableAction event = action(null);

        // when
        publish(event);

        // then
        await().atMost(MAX_WAIT).until(() -> stored(event) && !bodiesOf(event).isEmpty() && pending(event) == 0);
        assertThat(RECEIVER.received().stream().filter(r -> r.body().contains(event.eventId().toString())))
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.serviceKey()).isEqualTo("clave-de-prueba");
                    assertThat(r.body()).contains("\"eventId\":\"" + event.eventId() + "\"");
                });
    }

    @Test
    void rolledBackAction_isNeitherSentNorStored() {
        // given: criterio 2
        AuditableAction event = action(null);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            events.publishEvent(event);
            status.setRollbackOnly();
        });

        // then
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> bodiesOf(event).isEmpty() && !stored(event));
    }

    @Test
    void serviceDown_actionsAreStoredAndAllOfThemArriveWhenItRecovers() {
        // given: criterio 3
        RECEIVER.replyAlways(Reply.status(503));
        List<AuditableAction> actions = IntStream.range(0, 5).mapToObj(i -> action(null)).toList();

        // when
        actions.forEach(this::publish);

        // then: las cinco se guardan y sus envíos quedan pendientes
        await().atMost(MAX_WAIT).until(() -> actions.stream().allMatch(this::stored));
        await().atMost(MAX_WAIT).until(() -> actions.stream().noneMatch(a -> bodiesOf(a).isEmpty()));
        assertThat(actions.stream().mapToInt(this::pendingDeliveries).sum()).isEqualTo(5);

        // and: al volver el servicio llegan las cinco sin intervención
        int receivedWhileDown = RECEIVER.received().size();
        RECEIVER.replyAlways(Reply.status(201));
        await().atMost(MAX_WAIT).until(() -> actions.stream().allMatch(a -> pending(a) == 0));
        assertThat(actions).allSatisfy(a -> assertThat(RECEIVER.received()
                .subList(receivedWhileDown, RECEIVER.received().size()))
                .anySatisfy(r -> assertThat(r.body()).contains(a.eventId().toString())));
    }

    @Test
    void connectionCutAfterReceiving_isResentWithTheSameEventId() {
        // given: criterio 4, el receptor lee el evento y corta en los tres intentos
        RECEIVER.reply(Reply.drop(), Reply.drop(), Reply.drop());
        AuditableAction event = action(null);

        // when
        publish(event);

        // then: el reenvío lleva el mismo sobre, con el mismo eventId
        await().atMost(MAX_WAIT).until(() -> bodiesOf(event).size() >= 4 && pending(event) == 0);
        assertThat(bodiesOf(event).stream().distinct()).singleElement()
                .satisfies(body -> assertThat(body).contains("\"eventId\":\"" + event.eventId() + "\""));
    }

    @Test
    void delivery_runsWithoutATransactionOrAConnection() {
        // given: criterio 5, se apunta lo que tiene el hilo del listener durante la entrega
        Map<UUID, Boolean> holdsTransaction = new ConcurrentHashMap<>();
        doAnswer(invocation -> {
            EventEnvelope envelope = invocation.getArgument(1);
            holdsTransaction.put(envelope.eventId(), TransactionSynchronizationManager.isActualTransactionActive()
                    || !TransactionSynchronizationManager.getResourceMap().isEmpty());
            return invocation.callRealMethod();
        }).when(client).deliver(eq("audit"), any());
        AuditableAction event = action(null);

        // when
        publish(event);

        // then
        await().atMost(MAX_WAIT).until(() -> holdsTransaction.containsKey(event.eventId()) && pending(event) == 0);
        assertThat(holdsTransaction.get(event.eventId())).isFalse();
    }

    @Test
    void citizenIsSentWithoutNameAndStaffWithIt() {
        // given: criterios 7 y 8, con usuarios reales de la base
        Long citizen = user("vecina022@ejemplo.es", "Carmen Vecina", Role.CITIZEN);
        Long operator = user("operadora022@ejemplo.es", "Olga Operadora", Role.OPERATOR);
        AuditableAction byCitizen = action(citizen);
        AuditableAction byStaff = action(operator);

        // when
        publish(byCitizen);
        publish(byStaff);

        // then
        await().atMost(MAX_WAIT).until(() -> pending(byCitizen) == 0 && pending(byStaff) == 0
                && !bodiesOf(byCitizen).isEmpty() && !bodiesOf(byStaff).isEmpty());
        assertThat(bodiesOf(byCitizen).get(0))
                .contains("\"id\":" + citizen, "\"role\":\"CITIZEN\"")
                .doesNotContain("Carmen");
        assertThat(bodiesOf(byStaff).get(0))
                .contains("\"id\":" + operator, "\"role\":\"OPERATOR\"", "\"name\":\"Olga Operadora\"");
    }

    private Long user(String email, String name, Role role) {
        return users.saveAndFlush(User.register(email, "hash", name, role, Instant.now())).getId();
    }

    private static AuditableAction action(Long actorId) {
        return AuditableAction.of(actorId, "DEPARTMENT_UPDATED", "DEPARTMENT", 4L, null, Instant.now());
    }

    private void publish(AuditableAction event) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> events.publishEvent(event));
    }

    private List<String> bodiesOf(AuditableAction event) {
        return RECEIVER.received().stream().map(FakeReceiver.Received::body)
                .filter(body -> body.contains(event.eventId().toString())).toList();
    }

    private boolean stored(AuditableAction event) {
        return repository.count((root, query, cb) -> cb.equal(root.get("eventId"), event.eventId())) == 1;
    }

    // Publicaciones sin completar de cualquier listener (las completadas se borran)
    private int pending(AuditableAction event) {
        return pendingOf(event, "%");
    }

    private int pendingDeliveries(AuditableAction event) {
        return pendingOf(event, "%AuditDeliveryListener%");
    }

    private int pendingOf(AuditableAction event, String listener) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'eventId' = ? AND listener_id LIKE ?
                """, Integer.class, AuditableAction.class.getName(), event.eventId().toString(), listener);
    }

    private static FakeReceiver start() {
        try {
            return new FakeReceiver();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
