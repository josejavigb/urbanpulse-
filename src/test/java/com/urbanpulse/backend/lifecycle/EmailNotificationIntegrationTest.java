package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.notification.NotificationCreated;
import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Notificaciones por correo de punta a punta contra PostgreSQL real (spec lifecycle/005, criterios 1 a 6): HTTP,
 * acción, aviso en la app, evento NotificationCreated, envío y estado de entrega. JavaMailSender y UserDirectory están
 * simulados: cada usuario tiene su propia dirección, y los envíos se anotan por dirección para que un listener
 * asíncrono de otro test que llegue tarde no cuente. El envío va en otro hilo después del commit: se espera con
 * Awaitility. Los reintentos de la spec lifecycle/008 esperan 100 ms entre intentos, en lugar de 2 s.
 */
@SpringBootTest(properties = "urbanpulse.mail.retry-delay=100ms")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class EmailNotificationIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(170_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String SUBJECT = "UrbanPulse: novedades en tu incidencia";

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

    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoBean
    private JavaMailSender mailSender;

    // Cada intento de envío, con el resultado; los tests filtran por la dirección de su usuario
    private final List<SimpleMailMessage> attempts = new CopyOnWriteArrayList<>();
    private final Set<String> failingAddresses = new CopyOnWriteArraySet<>();
    // Cuántas conexiones más se rechazan para cada dirección (spec lifecycle/008)
    private final Map<String, Integer> refusedConnections = new ConcurrentHashMap<>();

    @BeforeEach
    void recordSends() {
        attempts.clear();
        failingAddresses.clear();
        refusedConnections.clear();
        when(userDirectory.emailOf(any())).thenAnswer(invocation -> Optional.of(addressOf(invocation.getArgument(0))));
        doAnswer(invocation -> {
            SimpleMailMessage message = invocation.getArgument(0);
            attempts.add(message);
            if (refusedConnections.computeIfPresent(message.getTo()[0], (address, left) -> left - 1) != null
                    && refusedConnections.get(message.getTo()[0]) >= 0) {
                throw new MailSendException("Mail server connection failed", new ConnectException("Connection refused"));
            }
            if (failingAddresses.contains(message.getTo()[0])) {
                throw new MailSendException("SMTP caído");
            }
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void criterion1_withEmailEnabled_sendsOneMailAndMarksSent() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        enableEmail(citizen);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "request-info", "Falta una foto");

        // then: el correo lleva el asunto fijo y el mismo mensaje que el aviso en la app
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> "SENT".equals(emailStatusOf(citizen)));
        assertThat(attemptsTo(citizen)).singleElement().satisfies(mail -> {
            assertThat(mail.getSubject()).isEqualTo(SUBJECT);
            assertThat(mail.getFrom()).isEqualTo("no-reply@urbanpulse.dev");
            assertThat(mail.getText()).isEqualTo(messageOf(citizen));
        });
    }

    @Test
    void criterion2_withoutPreferenceOrDisabled_sendsNothingAndKeepsNull() throws Exception {
        // given: uno sin fila y otro que la activa y la vuelve a desactivar
        long withoutRow = NEXT_USER.incrementAndGet();
        long disabled = NEXT_USER.incrementAndGet();
        long first = incidentOf(withoutRow);
        long second = incidentOf(disabled);
        enableEmail(disabled);
        asUser(disabled, Role.CITIZEN);
        putPreference(false);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when
        action(first, "request-info", "Falta una foto");
        action(second, "request-info", "Falta una foto");

        // then: el aviso en la app llega, sin correo
        await().atMost(MAX_WAIT).until(() -> countFor(withoutRow) == 1 && countFor(disabled) == 1);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> attemptsTo(withoutRow).isEmpty() && attemptsTo(disabled).isEmpty());
        assertThat(emailStatusOf(withoutRow)).isNull();
        assertThat(emailStatusOf(disabled)).isNull();
    }

    @Test
    void criterion3_whenSendingFails_marksFailedAndKeepsNotificationAndAction() throws Exception {
        // given
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        enableEmail(citizen);
        failingAddresses.add(addressOf(citizen));
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when
        MvcResult result = action(incidentId, "validate", "Datos completos");

        // then: la acción y el aviso en la app se mantienen, y la entrega queda en FAILED
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> "FAILED".equals(emailStatusOf(citizen)));
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.VALIDATED);
        asUser(citizen, Role.CITIZEN);
        String body = mvc.perform(get("/api/v1/notifications")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].message")).containsExactly(messageOf(citizen));
    }

    @Test
    void criterion4_sameEventTwice_sendsOnce() {
        // given: el mismo evento entregado dos veces
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        enableEmailDirectly(citizen);
        IncidentStatusChanged event = new IncidentStatusChanged(incidentId, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, NEXT_USER.incrementAndGet(), Instant.parse("2026-10-30T10:00:00.123456Z"));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // when
        transaction.executeWithoutResult(status -> events.publishEvent(event));
        transaction.executeWithoutResult(status -> events.publishEvent(event));

        // then
        await().atMost(MAX_WAIT).until(() -> "SENT".equals(emailStatusOf(citizen)));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> attemptsTo(citizen).size() == 1);
        assertThat(countFor(citizen)).isEqualTo(1);
    }

    @Test
    void spec029criterion13_onlyOneReporterWithEmail_sendsOneMailWithTheTitleOfThatReport() throws Exception {
        // given: dos reportes unidos y solo la segunda persona con el correo activado
        long first = NEXT_USER.incrementAndGet();
        long second = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(first);
        long absorbed = incidentOf(second, "Farola sin luz");
        enableEmail(second);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        incidentService.merge(incidentId, absorbed, "Es la misma", UUID.randomUUID());

        // when
        action(incidentId, "validate", "Datos completos");

        // then
        await().atMost(MAX_WAIT).until(() -> "SENT".equals(emailStatusOf(second)) && countFor(first) == 1);
        assertThat(emailStatusOf(first)).isNull();
        assertThat(attemptsTo(first)).isEmpty();
        assertThat(attemptsTo(second)).singleElement().extracting(SimpleMailMessage::getText)
                .isEqualTo("Tu incidencia «Farola sin luz» está validada.");
    }

    @Test
    void criterion5_preferenceGetPutGet_onlyForTheCurrentUser() throws Exception {
        // given
        long me = NEXT_USER.incrementAndGet();
        long other = NEXT_USER.incrementAndGet();
        asUser(me, Role.CITIZEN);

        // when / then: false si nunca la ha cambiado, el PUT responde lo mismo y el GET siguiente lo devuelve
        assertThat(emailEnabled(mvc.perform(get("/api/v1/notification-preferences")).andReturn())).isFalse();
        MvcResult updated = putPreference(true);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(emailEnabled(updated)).isTrue();
        assertThat(emailEnabled(putPreference(true))).isTrue();
        assertThat(emailEnabled(mvc.perform(get("/api/v1/notification-preferences")).andReturn())).isTrue();

        // y solo es la suya
        asUser(other, Role.CITIZEN);
        assertThat(emailEnabled(mvc.perform(get("/api/v1/notification-preferences")).andReturn())).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from notification_preferences where user_id = ?",
                Integer.class, me)).isEqualTo(1);
    }

    @Test
    void criterion6_failedIsNotRetriedOnAnotherEventOrRepublication() throws Exception {
        // given: el correo de la solicitud de información falla
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        enableEmail(citizen);
        failingAddresses.add(addressOf(citizen));
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        action(incidentId, "request-info", "Falta una foto");
        await().atMost(MAX_WAIT).until(() -> "FAILED".equals(emailStatusOf(citizen)));
        long failedId = jdbc.queryForObject("select id from notifications where recipient_id = ?", Long.class, citizen);
        String failedMessage = messageOf(citizen);
        failingAddresses.clear();

        // when: otro evento de la misma incidencia y el mismo NotificationCreated otra vez, que es lo que el registro
        // de eventos reenvía al arrancar si la publicación quedara incompleta
        action(incidentId, "validate", "Datos completos");
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> events.publishEvent(new NotificationCreated(failedId)));

        // then: el aviso nuevo se envía; el que falló se intentó una sola vez y sigue en FAILED
        await().atMost(MAX_WAIT).until(() -> attemptsTo(citizen).size() == 2);
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> attemptsTo(citizen).stream().filter(mail -> failedMessage.equals(mail.getText())).count() == 1);
        assertThat(jdbc.queryForObject("select email_status from notifications where id = ?", String.class, failedId))
                .isEqualTo("FAILED");
    }

    @Test
    void spec008criterion5_connectionRefusedTwice_retriesAndSendsOnce() throws Exception {
        // given: el servidor rechaza las dos primeras conexiones
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        enableEmail(citizen);
        refusedConnections.put(addressOf(citizen), 2);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when
        action(incidentId, "request-info", "Falta una foto");

        // then: tres intentos, uno entregado, y la entrega en SENT
        await().atMost(MAX_WAIT).until(() -> "SENT".equals(emailStatusOf(citizen)));
        assertThat(attemptsTo(citizen)).hasSize(3);
    }

    @Test
    void spec008criterion8_sendingAfterACrash_isNotSentAgain() {
        // given: un correo reservado (SENDING) por un proceso que cayó durante el envío
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = incidentOf(citizen);
        jdbc.update("""
                insert into notifications (recipient_id, incident_id, message, read, event_key, created_at, email_status)
                values (?, ?, 'Aviso', false, ?, now(), 'SENDING')""", citizen, incidentId, "spec008:" + citizen);
        long sendingId = jdbc.queryForObject("select id from notifications where recipient_id = ?", Long.class, citizen);

        // when: el registro de eventos reenvía NotificationCreated al arrancar
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> events.publishEvent(new NotificationCreated(sendingId)));

        // then
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3)).until(() -> attemptsTo(citizen).isEmpty());
        assertThat(emailStatusOf(citizen)).isEqualTo("SENDING");
    }

    // Simula al usuario actual (LifecycleTestUsers.asUser)
    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private long incidentOf(long reporterId) {
        return incidentOf(reporterId, "Farola apagada");
    }

    private long incidentOf(long reporterId, String title) {
        when(currentUserService.currentUserId()).thenReturn(reporterId);
        return incidentService.create(new ReportIncidentCommand(
                title, null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    // El ciudadano activa el correo con su PUT (criterio 5)
    private void enableEmail(long userId) throws Exception {
        asUser(userId, Role.CITIZEN);
        assertThat(putPreference(true).getResponse().getStatus()).isEqualTo(200);
    }

    // Sin petición: para los casos que publican el evento directamente
    private void enableEmailDirectly(long userId) {
        jdbc.update("insert into notification_preferences (user_id, email_enabled, updated_at) values (?, true, now())",
                userId);
    }

    private MvcResult putPreference(boolean emailEnabled) throws Exception {
        return mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emailEnabled\": " + emailEnabled + "}")).andReturn();
    }

    private static boolean emailEnabled(MvcResult result) throws Exception {
        return JsonPath.<Boolean>read(result.getResponse().getContentAsString(), "$.emailEnabled");
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + reason + "\"}")).andReturn();
    }

    private static String addressOf(Long userId) {
        return "usuario-" + userId + "@urbanpulse.test";
    }

    private List<SimpleMailMessage> attemptsTo(long userId) {
        return attempts.stream().filter(mail -> addressOf(userId).equals(mail.getTo()[0])).toList();
    }

    private int countFor(long recipient) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ?", Integer.class,
                recipient);
    }

    // El último aviso del usuario: su estado de entrega y su mensaje
    private String emailStatusOf(long recipient) {
        List<String> statuses = jdbc.queryForList(
                "select email_status from notifications where recipient_id = ? order by id desc", String.class, recipient);
        if (statuses.isEmpty()) {
            return null;
        }
        return statuses.get(0);
    }

    private String messageOf(long recipient) {
        return jdbc.queryForObject(
                "select message from notifications where recipient_id = ? order by id desc limit 1", String.class,
                recipient);
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }
}
