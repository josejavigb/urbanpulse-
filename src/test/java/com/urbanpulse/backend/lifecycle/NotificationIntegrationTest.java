package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Notificaciones de punta a punta contra PostgreSQL real (spec lifecycle/003, criterios 1 a 7, y número de
 * avisos sin leer de la spec lifecycle/009): HTTP, servicio,
 * evento, listener asíncrono y base de datos. El aviso se crea en otro hilo después del commit, así que se espera con
 * Awaitility; no hay ninguna aserción de tiempo. Sin @Transactional: el listener solo recibe el evento cuando la
 * transacción se confirma. El usuario se simula con asUser, cuyo requireAnyRole se comporta como el real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotificationIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(120_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private CurrentUserService currentUserService;

    // Espía real: guarda de verdad y, además, anota en qué hilo corre el listener (criterio 1)
    @MockitoSpyBean
    private NotificationRepository notificationRepository;

    // Cada intento de guardar un aviso, con su destinatario: los tests filtran por el suyo, para que un listener
    // asíncrono de otro test que llegue tarde no cuente (sin depender del orden de ejecución)
    private record Attempt(String thread, Long recipientId) {
    }

    private final List<Attempt> attempts = new CopyOnWriteArrayList<>();

    // El repositorio es un proxy JDK de Spring Data: no hay método real al que llamar con callRealMethod(). El espía
    // de @MockitoSpyBean delega en el bean real con su respuesta por defecto, así que se reutiliza esa.
    @BeforeEach
    void recordAttempts() {
        attempts.clear();
        Answer<?> delegateToRealBean = mockingDetails(notificationRepository).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Notification notification = invocation.getArgument(0);
            attempts.add(new Attempt(Thread.currentThread().getName(), notification.getRecipientId()));
            return delegateToRealBean.answer(invocation);
        }).when(notificationRepository).insertIfAbsent(any());
    }

    @Test
    void criterion1_statusChangedByOperator_notifiesTheReporterFromAnotherThread() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        String requestThread = Thread.currentThread().getName();

        // when
        MvcResult result = action(incidentId, "validate", "Datos completos");

        // then: la petición responde sin el aviso, y el aviso llega después, creado en otro hilo
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> countFor(citizen) == 1);
        assertThat(messagesFor(citizen)).containsExactly("Tu incidencia «Farola apagada» está validada.");
        assertThat(attemptsFor(citizen)).isNotEmpty().extracting(Attempt::thread).doesNotContain(requestThread);
    }

    @Test
    void criterion2_citizenReopensOwnIncident_isNotNotified() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = action(incidentId, "reopen", "Sigue apagada");

        // then: el cambio se hace, pero durante un rato no aparece ningún aviso para él
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3)).until(() -> countFor(citizen) == 0);
    }

    @Test
    void confirm_citizenConfirmsOwnIncident_isNotNotified() throws Exception {
        // given (spec lifecycle/016, criterio 3)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = mvc.perform(post("/api/v1/incidents/" + incidentId + ":confirm")).andReturn();

        // then: el cambio se hace, pero durante un rato no aparece ningún aviso para él
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3)).until(() -> countFor(citizen) == 0);
    }

    @Test
    void criterion3_requestInfo_notifiesTheReporterWithTheReason() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "request-info", "Falta una foto de la farola");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> countFor(citizen) == 1);
        assertThat(messagesFor(citizen)).containsExactly(
                "Te piden más información sobre tu incidencia «Farola apagada»: Falta una foto de la farola");
    }

    @Test
    void criterion4_ownerRepliesToPendingRequest_notifiesTheOperatorWhoAsked() throws Exception {
        // given: un operador pide información
        long citizen = LifecycleTestUsers.create(jdbc, "Ana Ruiz", Role.CITIZEN);
        long incidentId = incidentOf(citizen);
        long operator = NEXT_USER.incrementAndGet();
        asUser(operator, Role.OPERATOR);
        action(incidentId, "request-info", "Falta una foto");

        // when: el dueño contesta con un comentario
        asUser(citizen, Role.CITIZEN);
        MvcResult comment = comment(incidentId, "Adjunto la foto");

        // then
        assertThat(comment.getResponse().getStatus()).isEqualTo(201);
        await().atMost(MAX_WAIT).until(() -> countFor(operator) == 1);
        assertThat(messagesFor(operator)).containsExactly(
                "El ciudadano ha respondido a tu solicitud de información sobre la incidencia «Farola apagada».");
    }

    @Test
    void criterion4_twoRepliesToPendingRequest_notifyTheOperatorTwice() throws Exception {
        // given: un operador pide información
        long citizen = LifecycleTestUsers.create(jdbc, "Ana Ruiz", Role.CITIZEN);
        long incidentId = incidentOf(citizen);
        long operator = NEXT_USER.incrementAndGet();
        asUser(operator, Role.OPERATOR);
        action(incidentId, "request-info", "Falta una foto");

        // when: el dueño contesta dos veces seguidas, con la solicitud todavía pendiente
        asUser(citizen, Role.CITIZEN);
        MvcResult first = comment(incidentId, "Adjunto la foto");
        MvcResult second = comment(incidentId, "Y otra desde más cerca");
        long firstId = JsonPath.<Number>read(first.getResponse().getContentAsString(), "$.id").longValue();
        long secondId = JsonPath.<Number>read(second.getResponse().getContentAsString(), "$.id").longValue();

        // then: un aviso al operador por cada comentario
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        await().atMost(MAX_WAIT).until(() -> countFor(operator) == 2);
        assertThat(countByKey("CommentAdded:" + firstId)).isEqualTo(1);
        assertThat(countByKey("CommentAdded:" + secondId)).isEqualTo(1);
    }

    @Test
    void criterion4_commentWithoutPendingRequest_notifiesNobody() throws Exception {
        // given: una incidencia sin solicitud de información
        long citizen = LifecycleTestUsers.create(jdbc, "Ana Ruiz", Role.CITIZEN);
        long incidentId = incidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult comment = comment(incidentId, "Sigue apagada");
        long commentId = JsonPath.<Number>read(comment.getResponse().getContentAsString(), "$.id").longValue();

        // then: durante un rato no aparece ningún aviso de ese comentario
        assertThat(comment.getResponse().getStatus()).isEqualTo(201);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> countByKey("CommentAdded:" + commentId) == 0);
    }

    @Test
    void criterion5_whenTheNotificationFails_theConfirmedChangeIsKept() throws Exception {
        // given: una CHECK que rechaza cualquier fila nueva hace fallar el aviso
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        jdbc.execute("ALTER TABLE notifications ADD CONSTRAINT notifications_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            MvcResult result = action(incidentId, "validate", "Datos completos");

            // then: la acción responde bien y su cambio queda; se espera a que el listener lo intente antes de
            // quitar la CHECK, para que no guarde el aviso después
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            await().atMost(MAX_WAIT).until(() -> !attemptsFor(citizen).isEmpty());
        } finally {
            jdbc.execute("ALTER TABLE notifications DROP CONSTRAINT notifications_test_block_check");
        }
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(countFor(citizen)).isZero();
    }

    @Test
    void criterion5_sameEventTwice_leavesOneNotification() {
        // given: como si el evento se entregara dos veces (el reenvío al arrancar lo da el registro de publicaciones de Spring Modulith, #82, D-L10)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        IncidentStatusChanged event = new IncidentStatusChanged(incidentId, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, NEXT_USER.incrementAndGet(), Instant.parse("2026-10-29T10:00:00.123456Z"));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when
        transaction.executeWithoutResult(status -> events.publishEvent(event));
        transaction.executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> attemptsFor(citizen).size() == 2);
        assertThat(countFor(citizen)).isEqualTo(1);
    }

    @Test
    void criterion6_myNotifications_onlyMineNewestFirstAcrossPages() throws Exception {
        // given
        long me = NEXT_USER.incrementAndGet();
        long other = NEXT_USER.incrementAndGet();
        Notification first = save(me, "k1", "2026-10-29T10:00:00Z");
        Notification second = save(me, "k2", "2026-10-29T11:00:00Z");
        save(other, "k3", "2026-10-29T12:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        String page1 = list(1, null).getResponse().getContentAsString();
        String token = JsonPath.read(page1, "$.nextPageToken");
        String page2 = list(1, token).getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<List<Integer>>read(page1, "$.items[*].id")).containsExactly(second.getId().intValue());
        assertThat(JsonPath.<List<Integer>>read(page2, "$.items[*].id")).containsExactly(first.getId().intValue());
        assertThat(JsonPath.<Object>read(page2, "$.nextPageToken")).isNull();
    }

    @Test
    void paginacion_myNotifications_withTiedCreatedAt_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: spec shared/003, criterio 2. Tres avisos míos a la misma hora, uno anterior y uno de otra persona
        long me = NEXT_USER.incrementAndGet();
        long other = NEXT_USER.incrementAndGet();
        Notification oldest = save(me, "t0", "2026-10-29T09:00:00Z");
        Notification tiedA = save(me, "t1", "2026-10-29T10:00:00Z");
        Notification tiedB = save(me, "t2", "2026-10-29T10:00:00Z");
        Notification tiedC = save(me, "t3", "2026-10-29T10:00:00Z");
        save(other, "t4", "2026-10-29T10:00:00Z");
        asUser(me, Role.CITIZEN);

        // when: se recorren todas las páginas de dos en dos
        List<Long> walked = new ArrayList<>();
        String token = null;
        String page;
        do {
            page = list(2, token).getResponse().getContentAsString();
            JsonPath.<List<Number>>read(page, "$.items[*].id").forEach(id -> walked.add(id.longValue()));
            token = JsonPath.read(page, "$.nextPageToken");
        } while (token != null && walked.size() <= 4);

        // then: el empate se desempata por id descendente, sin repetir ni perder ninguno, y la última página es nula
        assertThat(walked).containsExactly(tiedC.getId(), tiedB.getId(), tiedA.getId(), oldest.getId());
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void dateFilter_oneDay_returnsOnlyMineOfThatMadridDayNewestFirst() throws Exception {
        // given (spec lifecycle/019, criterios 1 y 6): en diciembre Madrid es UTC+1
        long me = NEXT_USER.incrementAndGet();
        save(me, "d5", "2026-12-05T10:00:00Z");
        Notification morning = save(me, "d6a", "2026-12-06T09:00:00Z");
        Notification evening = save(me, "d6b", "2026-12-06T18:00:00Z");
        save(me, "d7", "2026-12-07T10:00:00Z");
        save(NEXT_USER.incrementAndGet(), "other", "2026-12-06T12:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        MvcResult result = listInRange(20, null, "2026-12-06", "2026-12-06");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(idsOf(result)).containsExactly(evening.getId().intValue(), morning.getId().intValue());
    }

    @Test
    void dateFilter_aroundMidnightAndOnTheMarchChange_usesTheMadridDay() throws Exception {
        // given (spec lifecycle/019, criterio 2)
        long me = NEXT_USER.incrementAndGet();
        save(me, "late6", "2026-12-06T22:30:00Z");                         // 23:30 del 6 en Madrid
        Notification early7 = save(me, "early7", "2026-12-06T23:30:00Z");  // 00:30 del 7 en Madrid
        Notification march = save(me, "march", "2026-03-28T23:30:00Z");   // 00:30 del 29 de marzo en Madrid
        asUser(me, Role.CITIZEN);

        // when
        MvcResult day7 = listInRange(20, null, "2026-12-07", "2026-12-07");
        MvcResult changeDay = listInRange(20, null, "2026-03-29", "2026-03-29");

        // then
        assertThat(idsOf(day7)).containsExactly(early7.getId().intValue());
        assertThat(idsOf(changeDay)).containsExactly(march.getId().intValue());
    }

    @Test
    void dateFilter_withOnlyOneEndOrNone_keepsTheOtherOpen() throws Exception {
        // given (spec lifecycle/019, criterio 3)
        long me = NEXT_USER.incrementAndGet();
        Notification d5 = save(me, "d5", "2026-12-05T10:00:00Z");
        Notification d6 = save(me, "d6", "2026-12-06T10:00:00Z");
        Notification d7 = save(me, "d7", "2026-12-07T10:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        MvcResult onlyFrom = listInRange(20, null, "2026-12-06", null);
        MvcResult onlyTo = listInRange(20, null, null, "2026-12-06");
        MvcResult none = listInRange(20, null, null, null);

        // then
        assertThat(idsOf(onlyFrom)).containsExactly(d7.getId().intValue(), d6.getId().intValue());
        assertThat(idsOf(onlyTo)).containsExactly(d6.getId().intValue(), d5.getId().intValue());
        assertThat(idsOf(none)).containsExactly(d7.getId().intValue(), d6.getId().intValue(), d5.getId().intValue());
    }

    @Test
    void dateFilter_acrossPagesWithTies_returnsEveryNotificationOfTheRangeOnce() throws Exception {
        // given (spec lifecycle/019, criterios 4 y 5): dos avisos con el mismo instante en el límite de una página
        long me = NEXT_USER.incrementAndGet();
        save(me, "outside", "2026-12-08T10:00:00Z");
        Notification a = save(me, "a", "2026-12-06T08:00:00Z");
        Notification b = save(me, "b", "2026-12-06T09:00:00Z");
        Notification c = save(me, "c", "2026-12-06T09:00:00Z");
        Notification d = save(me, "d", "2026-12-06T10:00:00Z");
        Notification e = save(me, "e", "2026-12-06T11:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        List<Integer> seen = new java.util.ArrayList<>();
        String token = null;
        int pages = 0;
        do {
            String page = listInRange(2, token, "2026-12-06", "2026-12-06").getResponse().getContentAsString();
            seen.addAll(JsonPath.<List<Integer>>read(page, "$.items[*].id"));
            token = JsonPath.read(page, "$.nextPageToken");
            pages++;
        } while (token != null && pages < 10);

        // then
        assertThat(seen).containsExactly(e.getId().intValue(), d.getId().intValue(), c.getId().intValue(),
                b.getId().intValue(), a.getId().intValue());
        assertThat(pages).isEqualTo(3);
    }

    @Test
    void dateFilter_rangeWithoutNotifications_returnsEmptyPage() throws Exception {
        // given (spec lifecycle/019, criterio 10)
        long me = NEXT_USER.incrementAndGet();
        save(me, "d6", "2026-12-06T10:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        String page = listInRange(20, null, "2026-11-01", "2026-11-30").getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<List<Integer>>read(page, "$.items")).isEmpty();
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void dateFilter_doesNotChangeTheUnreadCount() throws Exception {
        // given (spec lifecycle/019, criterio 11)
        long me = NEXT_USER.incrementAndGet();
        save(me, "d5", "2026-12-05T10:00:00Z");
        save(me, "d6", "2026-12-06T10:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        listInRange(20, null, "2026-12-06", "2026-12-06");

        // then
        assertThat(unreadCount()).isEqualTo(2);
    }

    @Test
    void dateFilter_invalidRanges_return422OnTheirField() throws Exception {
        // given (spec lifecycle/019, criterios 7 y 9)
        asUser(NEXT_USER.incrementAndGet(), Role.CITIZEN);

        // when
        MvcResult reversed = listInRange(20, null, "2026-12-07", "2026-12-06");
        MvcResult overflow = listInRange(20, null, null, "+999999999-12-31");

        // then
        assertThat(reversed.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(reversed.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("VALIDATION_ERROR");
        assertThat(JsonPath.<String>read(reversed.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("createdFrom");
        assertThat(overflow.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(overflow.getResponse().getContentAsString(), "$.errors[0].field"))
                .isEqualTo("createdTo");
    }

    @Test
    void criterion7_markRead_isIdempotentAndOthersGive404() throws Exception {
        // given
        long me = NEXT_USER.incrementAndGet();
        Notification mine = save(me, "k1", "2026-10-29T10:00:00Z");
        Notification others = save(NEXT_USER.incrementAndGet(), "k2", "2026-10-29T10:00:00Z");
        asUser(me, Role.CITIZEN);

        // when
        MvcResult once = markRead(mine.getId());
        MvcResult twice = markRead(mine.getId());
        MvcResult foreign = markRead(others.getId());

        // then
        assertThat(once.getResponse().getStatus()).isEqualTo(200);
        assertThat(twice.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(twice.getResponse().getContentAsString(), "$.read")).isTrue();
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(foreign.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("NOTIFICATION_NOT_FOUND");
        assertThat(jdbc.queryForObject("select read from notifications where id = ?", Boolean.class, mine.getId()))
                .isTrue();
        assertThat(jdbc.queryForObject("select read from notifications where id = ?", Boolean.class, others.getId()))
                .isFalse();
    }

    @Test
    void unreadCount_eachUserSeesOnlyTheirsAndItDropsOnceWhenMarkingRead() throws Exception {
        // given (spec lifecycle/009, criterios 3 y 4): 3 sin leer para mí y 1 para otro
        long me = NEXT_USER.incrementAndGet();
        long other = NEXT_USER.incrementAndGet();
        Notification mine = save(me, "k1", "2026-10-29T10:00:00Z");
        save(me, "k2", "2026-10-29T11:00:00Z");
        save(me, "k3", "2026-10-29T12:00:00Z");
        save(other, "k4", "2026-10-29T13:00:00Z");

        // when / then: cada uno ve solo el número de los suyos
        asUser(me, Role.CITIZEN);
        assertThat(unreadCount()).isEqualTo(3);
        asUser(other, Role.CITIZEN);
        assertThat(unreadCount()).isEqualTo(1);

        // when / then: al marcar uno baja a 2, y al marcar el mismo otra vez sigue en 2
        asUser(me, Role.CITIZEN);
        assertThat(markRead(mine.getId()).getResponse().getStatus()).isEqualTo(200);
        assertThat(unreadCount()).isEqualTo(2);
        assertThat(markRead(mine.getId()).getResponse().getStatus()).isEqualTo(200);
        assertThat(unreadCount()).isEqualTo(2);

        asUser(other, Role.CITIZEN);
        assertThat(unreadCount()).isEqualTo(1);
    }

    @Test
    void unreadCount_withoutNotificationsOrAllRead_returnsZero() throws Exception {
        // given (spec lifecycle/009, criterio 2): uno sin avisos y otro con su único aviso ya leído
        long withoutNotifications = NEXT_USER.incrementAndGet();
        long allRead = NEXT_USER.incrementAndGet();
        Notification read = save(allRead, "k1", "2026-10-29T10:00:00Z");

        // when / then
        asUser(withoutNotifications, Role.CITIZEN);
        assertThat(unreadCount()).isZero();
        asUser(allRead, Role.CITIZEN);
        assertThat(markRead(read.getId()).getResponse().getStatus()).isEqualTo(200);
        assertThat(unreadCount()).isZero();
    }

    // Simula al usuario actual (LifecycleTestUsers.asUser)
    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private long incidentOf(long reporterId) {
        when(currentUserService.currentUserId()).thenReturn(reporterId);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private Notification save(long recipient, String eventKey, String createdAt) {
        return notificationRepository.save(Notification.create(recipient, 42L, "Mensaje", eventKey + ":" + recipient,
                Instant.parse(createdAt)));
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + reason + "\"}")).andReturn();
    }

    private MvcResult comment(long incidentId, String body) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + "/comments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"" + body + "\"}")).andReturn();
    }

    private MvcResult list(int pageSize, String pageToken) throws Exception {
        var request = get("/api/v1/notifications").param("pageSize", String.valueOf(pageSize));
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private MvcResult listInRange(int pageSize, String pageToken, String createdFrom, String createdTo)
            throws Exception {
        var request = get("/api/v1/notifications").param("pageSize", String.valueOf(pageSize));
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        if (createdFrom != null) {
            request.param("createdFrom", createdFrom);
        }
        if (createdTo != null) {
            request.param("createdTo", createdTo);
        }
        return mvc.perform(request).andReturn();
    }

    private static List<Integer> idsOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].id");
    }

    private MvcResult markRead(long notificationId) throws Exception {
        return mvc.perform(post("/api/v1/notifications/" + notificationId + ":read")).andReturn();
    }

    private long unreadCount() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/notifications/unread-count")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.<Number>read(result.getResponse().getContentAsString(), "$.unreadCount").longValue();
    }

    private List<Attempt> attemptsFor(long recipient) {
        return attempts.stream().filter(attempt -> attempt.recipientId() == recipient).toList();
    }

    private int countFor(long recipient) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ?", Integer.class,
                recipient);
    }

    private int countByKey(String eventKey) {
        return jdbc.queryForObject("select count(*) from notifications where event_key = ?", Integer.class, eventKey);
    }

    private List<String> messagesFor(long recipient) {
        return jdbc.queryForList("select message from notifications where recipient_id = ? order by id", String.class,
                recipient);
    }

    private IncidentStatus statusOf(long incidentId) {
        Map<String, Object> row = jdbc.queryForMap("select status from incidents where id = ?", incidentId);
        return IncidentStatus.valueOf((String) row.get("status"));
    }
}
