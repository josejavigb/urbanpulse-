package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.AddCommentCommand;
import com.urbanpulse.backend.incidents.CommentService;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cierre automático por plazo de punta a punta contra PostgreSQL real (spec lifecycle/006): tarea, servicio, base de
 * datos, evento, aviso y auditoría. La tarea se llama directamente, sin esperar al cron (decisión 9); la resolución se
 * fecha en el pasado insertando su StatusChange. Otros tests dejan candidatas en la misma base de datos, así que
 * cada test comprueba solo sus incidencias. El aviso y la auditoría se guardan en otro hilo después del commit: se
 * esperan con Awaitility.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
class AutoCloseIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(140_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String REASON = "Cierre automático por plazo: 7 días resuelta sin reabrir";

    @Autowired
    private AutoCloseTask task;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private CommentService commentService;

    @Autowired
    private StatusChangeService statusChangeService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private MeterRegistry registry;

    @MockitoBean
    private CurrentUserService currentUserService;

    // El espía es real: solo se simula la selección en los criterios 5 y 6, para meter una candidata que ya no lo es.
    @MockitoSpyBean
    private StatusChangeRepository statusChangeRepository;

    @Test
    void closeExpired_resolvedLongerThanTheDeadline_closesWithSystemActorAndPublishesEvent() {
        // given (criterio 1)
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        Map<String, Object> last = lastChangeOf(incidentId);
        assertThat(last).containsEntry("from_status", "RESOLVED").containsEntry("to_status", "CLOSED")
                .containsEntry("reason", REASON);
        assertThat(last.get("actor_id")).isNull();
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.fromStatus()).isEqualTo(IncidentStatus.RESOLVED);
                    assertThat(event.toStatus()).isEqualTo(IncidentStatus.CLOSED);
                    assertThat(event.actorId()).isNull();
                });
    }

    @Test
    void closeExpired_resolvedWithinTheDeadline_keepsItResolved() {
        // given (criterio 2)
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 6);

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(lastChangeOf(incidentId)).containsEntry("to_status", "RESOLVED");
    }

    @Test
    void closeExpired_reopenedAfterResolving_keepsItReopened() {
        // given (criterio 3): el ciudadano la reabre con :reopen
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);
        asUser(citizen, Role.CITIZEN);
        statusChangeService.reopen(incidentId, "Sigue apagada");

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.REOPENED);
        assertThat(lastChangeOf(incidentId)).containsEntry("to_status", "REOPENED");
    }

    @Test
    void closeExpired_confirmedByTheCitizen_leavesItAlone() {
        // given (spec lifecycle/016, criterio 10): el ciudadano confirma antes de que pase la tarea
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);
        asUser(citizen, Role.CITIZEN);
        statusChangeService.confirm(incidentId);

        // when
        task.closeExpired();

        // then: un solo cierre, el del ciudadano
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(changesTo(incidentId, IncidentStatus.CLOSED)).singleElement()
                .satisfies(change -> assertThat(((Number) change.get("actor_id")).longValue()).isEqualTo(citizen));
    }

    @Test
    void closeExpired_withCitizenCommentAfterResolving_closesAnyway() {
        // given (criterio 4): el comentario no reinicia el plazo
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);
        asUser(citizen, Role.CITIZEN);
        commentService.add(incidentId, new AddCommentCommand("No estoy del todo conforme"));

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
    }

    @Test
    void closeExpired_whenAnOperatorClosedItFirst_skipsItAndClosesTheRest(CapturedOutput output) {
        // given (criterio 5): la selección la devuelve, pero un operador la cierra antes de que la tarea llegue a ella.
        // La comprobación dentro de la transacción ve que su último cambio ya es CLOSED y no llega a changeStatus
        long closedByOperator = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        long other = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        long operator = asUser(Role.OPERATOR);
        statusChangeService.close(closedByOperator, "Comprobado en la zona");
        doReturn(List.of(closedByOperator, other)).when(statusChangeRepository)
                .findIncidentIdsWhoseLastChangeIs(any(), any());

        // when
        int closed = task.closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        assertThat(changesTo(closedByOperator, IncidentStatus.CLOSED)).singleElement()
                .satisfies(change -> assertThat(((Number) change.get("actor_id")).longValue()).isEqualTo(operator));
        assertThat(statusOf(other)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(output).contains("la incidencia " + closedByOperator + " ya no cumple el plazo");
    }

    @Test
    void closeExpired_whenAnotherTransactionHoldsTheIncident_ignoresThe409AndClosesTheRest(CapturedOutput output)
            throws Exception {
        // given (criterio 5): otra transacción tiene la fila bloqueada más de los 3 s de espera (spec incidents/007)
        long locked = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        long other = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        doReturn(List.of(locked, other)).when(statusChangeRepository).findIncidentIdsWhoseLastChangeIs(any(), any());
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread holder = new Thread(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForObject("select id from incidents where id = ? for update", Long.class, locked);
            holding.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        holder.start();
        assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

        // when
        int closed;
        try {
            closed = task.closeExpired();
        } finally {
            release.countDown();
            holder.join(10_000);
        }

        // then
        assertThat(closed).isEqualTo(1);
        assertThat(statusOf(locked)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesTo(locked, IncidentStatus.CLOSED)).isEmpty();
        assertThat(statusOf(other)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(output).contains("la incidencia " + locked + " no se cierra (INCIDENT_LOCKED)");
    }

    @Test
    void closeExpired_whenOneFails_logsItsIdAndClosesTheRest(CapturedOutput output) {
        // given (criterio 6): una candidata que falla por otra causa (no existe: 404)
        long missing = 999_999_999L;
        long other = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        doReturn(List.of(missing, other)).when(statusChangeRepository)
                .findIncidentIdsWhoseLastChangeIs(any(), any());

        // when
        int closed = task.closeExpired();

        // then
        assertThat(closed).isEqualTo(1);
        assertThat(statusOf(other)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(output).contains("fallo al cerrar la incidencia " + missing + " (INCIDENT_NOT_FOUND)");
    }

    @Test
    void closeExpired_notifiesTheCitizen() throws Exception {
        // given (criterio 7)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);

        // when
        task.closeExpired();

        // then
        await().atMost(MAX_WAIT).until(() -> notificationsOf(citizen, incidentId) == 1);
        asUser(citizen, Role.CITIZEN);
        MvcResult result = mvc.perform(get("/api/v1/notifications")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(result.getResponse().getContentAsString(), "$.items[*].message"))
                .containsExactly("Tu incidencia «Farola apagada» está cerrada.");
    }

    @Test
    void closeExpired_historyShowsNullActorToStaffAndOwner() throws Exception {
        // given (criterio 8)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);
        task.closeExpired();

        // when
        asUser(Role.OPERATOR);
        String asStaff = history(incidentId);
        asUser(citizen, Role.CITIZEN);
        String asOwner = history(incidentId);

        // then
        for (String body : List.of(asStaff, asOwner)) {
            assertThat(JsonPath.<String>read(body, "$.items[0].toStatus")).isEqualTo("CLOSED");
            assertThat(JsonPath.<String>read(body, "$.items[0].actor.type")).isEqualTo("SYSTEM");
            assertThat(JsonPath.<String>read(body, "$.items[0].reason")).isEqualTo(REASON);
        }
        assertThat(lastChangeOf(incidentId)).containsEntry("actor_id", null);
    }

    @Test
    @Tag("regression")
    void closeExpired_whenReopenedAndResolvedAgainDuringTheRun_doesNotCloseIt(CapturedOutput output) {
        // given (revisión de la #124): la selección la da como candidata, pero antes de cerrarla alguien la reabre y
        // la vuelve a resolver, así que su plazo empieza otra vez. El repositorio es un proxy de Spring Data: se
        // delega en el bean real con la respuesta por defecto del espía, no con callRealMethod
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        Answer<?> delegateToRealBean = mockingDetails(statusChangeRepository).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Object candidates = delegateToRealBean.answer(invocation);
            reopenAndResolveAgainNow(incidentId);
            return candidates;
        }).when(statusChangeRepository).findIncidentIdsWhoseLastChangeIs(any(), any());

        // when
        task.closeExpired();

        // then: sigue resuelta, sin cierre, y el motivo queda en el log con su id
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesTo(incidentId, IncidentStatus.CLOSED)).isEmpty();
        assertThat(output).contains("la incidencia " + incidentId + " ya no cumple el plazo");
    }

    @Test
    void closeExpired_twice_closesOnlyOnce() {
        // given (criterio 9)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedDaysAgo(citizen, 8);

        // when
        task.closeExpired();
        task.closeExpired();

        // then
        assertThat(changesTo(incidentId, IncidentStatus.CLOSED)).hasSize(1);
        await().atMost(MAX_WAIT).until(() -> closedAuditsOf(incidentId).size() == 1);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> notificationsOf(citizen, incidentId) == 1 && closedAuditsOf(incidentId).size() == 1);
    }

    @Test
    void closeExpired_auditsIncidentClosedWithNullActor() {
        // given (RF18)
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);

        // when
        task.closeExpired();

        // then
        await().atMost(MAX_WAIT).until(() -> closedAuditsOf(incidentId).size() == 1);
        Map<String, Object> audit = closedAuditsOf(incidentId).get(0);
        assertThat(audit.get("actor_id")).isNull();
        assertThat(audit).containsEntry("detail", "Motivo: " + REASON)
                .containsEntry("from_status", "RESOLVED").containsEntry("to_status", "CLOSED");
    }

    @Test
    void closeExpired_whenTheTransactionFails_leavesNoEventPublicationNorAudit(CapturedOutput output) {
        // given: una CHECK que rechaza cualquier fila nueva hace fallar el guardado del StatusChange
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        jdbc.execute("ALTER TABLE status_changes ADD CONSTRAINT status_changes_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            task.closeExpired();
        } finally {
            jdbc.execute("ALTER TABLE status_changes DROP CONSTRAINT status_changes_test_block_check");
        }

        // then: nada de la transacción queda, ni el evento en el registro de publicaciones ni la auditoría
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(changesTo(incidentId, IncidentStatus.CLOSED)).isEmpty();
        assertThat(output).contains("fallo al cerrar la incidencia " + incidentId);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM event_publication
                WHERE event_type = ? AND serialized_event::jsonb ->> 'incidentId' = ?""",
                Long.class, IncidentStatusChanged.class.getName(), String.valueOf(incidentId))).isZero();
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> closedAuditsOf(incidentId).isEmpty());
    }

    @Test
    void closeExpired_resolvedLongerThanTheDeadline_countsOneClosed() {
        // given (spec 014, criterio 4): solo esta candidata, para que no cuenten las que dejan otros tests
        long incidentId = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 8);
        doReturn(List.of(incidentId)).when(statusChangeRepository).findIncidentIdsWhoseLastChangeIs(any(), any());
        double closedBefore = statusChangesCount("CLOSED");
        double totalBefore = statusChangesCount(null);

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(statusChangesCount("CLOSED") - closedBefore).isEqualTo(1.0);
        assertThat(statusChangesCount(null) - totalBefore).isEqualTo(1.0);
    }

    @Test
    void closeExpired_whenItDiscardsTheCandidates_countsNothing() {
        // given (spec 014, criterio 4): una resuelta dentro del plazo y otra reabierta después de resolverse
        long withinDeadline = resolvedDaysAgo(NEXT_USER.incrementAndGet(), 6);
        long citizen = NEXT_USER.incrementAndGet();
        long reopened = resolvedDaysAgo(citizen, 8);
        asUser(citizen, Role.CITIZEN);
        statusChangeService.reopen(reopened, "Sigue apagada");
        doReturn(List.of(withinDeadline, reopened)).when(statusChangeRepository)
                .findIncidentIdsWhoseLastChangeIs(any(), any());
        double totalBefore = statusChangesCount(null);

        // when
        int closed = task.closeExpired();

        // then
        assertThat(closed).isZero();
        assertThat(statusChangesCount(null) - totalBefore).isZero();
    }

    // Valor del contador incident.status.changes de ese estado de destino, o la suma de todos si es null (spec 014)
    private double statusChangesCount(String toStatus) {
        return registry.find("incident.status.changes").counters().stream()
                .filter(counter -> toStatus == null || toStatus.equals(counter.getId().getTag("to_status")))
                .mapToDouble(Counter::count).sum();
    }

    private long asUser(Role role) {
        long userId = NEXT_USER.incrementAndGet();
        asUser(userId, role);
        return userId;
    }

    // Simula al usuario actual (LifecycleTestUsers.asUser)
    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    // Otro usuario la reabre y otro técnico la vuelve a resolver ahora: el último cambio es un RESOLVED reciente
    private void reopenAndResolveAgainNow(long incidentId) {
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'RESOLVED', 'REOPENED', 'Sigue apagada', now()),
                       (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Cambiada otra vez', now())""", incidentId, incidentId);
    }

    // Incidencia del ciudadano en RESOLVED, con su StatusChange IN_PROGRESS -> RESOLVED de hace days días
    private long resolvedDaysAgo(long reporterId, int days) {
        asUser(reporterId, Role.CITIZEN);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Farola cambiada', now() - make_interval(days => ?))""",
                incidentId, days);
        return incidentId;
    }

    private String history(long incidentId) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/incidents/" + incidentId + "/status-changes")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private Map<String, Object> lastChangeOf(long incidentId) {
        return jdbc.queryForMap("""
                select actor_id, from_status, to_status, reason from status_changes
                where incident_id = ? order by created_at desc, id desc limit 1""", incidentId);
    }

    private List<Map<String, Object>> changesTo(long incidentId, IncidentStatus status) {
        return jdbc.queryForList("select actor_id from status_changes where incident_id = ? and to_status = ?",
                incidentId, status.name());
    }

    private int notificationsOf(long recipientId, long incidentId) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ? and incident_id = ?",
                Integer.class, recipientId, incidentId);
    }

    private List<Map<String, Object>> closedAuditsOf(long incidentId) {
        return jdbc.queryForList("""
                select actor_id, detail, from_status, to_status from audit_logs
                where action = 'INCIDENT_CLOSED' and resource_type = 'INCIDENT' and resource_id = ?""", incidentId);
    }
}
