package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.notification.AutoCloseWarnings;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Cierre automático con el plazo de cada categoría y aviso previo, de punta a punta contra PostgreSQL real (spec
 * lifecycle/017, criterios 9 a 11, 13, 15, 16 y 18 a 20): tarea, plazos, servicio, avisos y correo. La tarea se llama
 * directamente, con el plazo general de 7 días y 2 de aviso de application.yml; la resolución se fecha en el pasado
 * insertando su StatusChange. Otros tests dejan candidatas y plazos en la misma base de datos, así que cada test
 * comprueba solo sus incidencias, cada una en una categoría propia. El correo va en otro hilo después del commit: se
 * espera con Awaitility.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AutoCloseByCategoryIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(318_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String WARNING_IN_TWO_DAYS = "Tu incidencia «Farola apagada» se cerrará automáticamente "
            + "dentro de 2 días. Si quieres, confírmala o reábrela antes.";

    @Autowired
    private AutoCloseTask task;

    @Autowired
    private AutoCloseWarnings warnings;

    @Autowired
    private AutoCloseDeadlineService deadlineService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoBean
    private JavaMailSender mailSender;

    // Cada correo enviado; los tests filtran por la dirección de su usuario
    private final List<SimpleMailMessage> sent = new CopyOnWriteArrayList<>();

    @BeforeEach
    void recordSends() {
        sent.clear();
        when(userDirectory.emailOf(any())).thenAnswer(invocation -> Optional.of(addressOf(invocation.getArgument(0))));
        doAnswer(invocation -> sent.add(invocation.getArgument(0))).when(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void closeExpired_categoryWithThreeDays_closesOneResolvedFourDaysAgoSayingThreeDays() {
        // given (criterio 9)
        long categoryId = categoryWithDeadline(3);
        long incidentId = resolvedAgo(NEXT_USER.incrementAndGet(), categoryId, "4 days");

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        Map<String, Object> last = lastChangeOf(incidentId);
        assertThat(last).containsEntry("to_status", "CLOSED")
                .containsEntry("reason", "Cierre automático por plazo: 3 días resuelta sin reabrir");
        assertThat(last.get("actor_id")).isNull();
    }

    @Test
    void closeExpired_categoryWithFifteenDays_keepsOneResolvedTenDaysAgo() {
        // given (criterio 10): más que el general de 7
        long categoryId = categoryWithDeadline(15);
        long incidentId = resolvedAgo(NEXT_USER.incrementAndGet(), categoryId, "10 days");

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void closeExpired_withoutCategoryOrWithoutItsOwnDeadline_usesTheGeneralOne() {
        // given (criterio 11): resueltas hace 8 días, sin categoría y en una categoría sin plazo propio
        long withoutCategory = resolvedAgo(NEXT_USER.incrementAndGet(), null, "8 days");
        long withoutDeadline = resolvedAgo(NEXT_USER.incrementAndGet(), activeCategory(), "8 days");
        long recent = resolvedAgo(NEXT_USER.incrementAndGet(), activeCategory(), "6 days");

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(withoutCategory)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(statusOf(withoutDeadline)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(lastChangeOf(withoutDeadline))
                .containsEntry("reason", "Cierre automático por plazo: 7 días resuelta sin reabrir");
        assertThat(statusOf(recent)).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void closeExpired_afterTheAdminShortensTheDeadline_closesWithTheNewOne() {
        // given (criterio 13 y decisión 10): resuelta hace 10 días con 15 y el ADMIN lo baja a 5
        long categoryId = categoryWithDeadline(15);
        long incidentId = resolvedAgo(NEXT_USER.incrementAndGet(), categoryId, "10 days");
        task.closeExpired();
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        setDeadline(categoryId, 5);

        // when
        task.closeExpired();

        // then: se cierra sin haber recibido aviso, consecuencia aceptada de la decisión 10
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        assertThat(lastChangeOf(incidentId))
                .containsEntry("reason", "Cierre automático por plazo: 5 días resuelta sin reabrir");
    }

    @Test
    void closeExpired_afterTheAdminLengthensTheDeadline_keepsItOpen() {
        // given (criterio 13): resuelta hace 10 días con 7 y el ADMIN lo sube a 15 antes de la ejecución
        long categoryId = categoryWithDeadline(7);
        long incidentId = resolvedAgo(NEXT_USER.incrementAndGet(), categoryId, "10 days");
        setDeadline(categoryId, 15);

        // when
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void closeExpired_insideTheWarningWindow_warnsTheOwnerOnceAndKeepsItResolved() {
        // given (criterios 15 y 16): plazo general de 7, resuelta hace 5 días y medio
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(citizen, null, "132 hours");

        // when: dos ejecuciones, como dos días seguidos o dos instancias
        task.closeExpired();
        task.closeExpired();

        // then
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(warningsOf(citizen, incidentId)).singleElement()
                .satisfies(warning -> assertThat(warning).containsEntry("message", WARNING_IN_TWO_DAYS));
    }

    @Test
    void closeExpired_insideTheWarningWindow_warnsEachReporterOnceAndLaterWhoJoins() {
        // given (spec 029, criterio 10): dos reportantes en la misma incidencia y un tercero que aún no se ha unido
        long ana = NEXT_USER.incrementAndGet();
        long luis = NEXT_USER.incrementAndGet();
        long eva = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(ana, null, "132 hours");
        long luisReport = reportOf(luis, "Farola de Luis");
        long evaReport = reportOf(eva, "Farola de Eva");
        merge(incidentId, luisReport);

        // when: dos ejecuciones, y la tercera se une entre medias
        task.closeExpired();
        assertThat(warningsOf(eva, evaReport)).isEmpty();
        merge(incidentId, evaReport);
        task.closeExpired();

        // then: cada persona, un aviso con el id y el título de su reporte
        assertThat(warningsOf(ana, incidentId)).extracting(warning -> warning.get("message"))
                .containsExactly(WARNING_IN_TWO_DAYS);
        assertThat(warningsOf(luis, luisReport)).extracting(warning -> warning.get("message"))
                .containsExactly(WARNING_IN_TWO_DAYS.replace("Farola apagada", "Farola de Luis"));
        assertThat(warningsOf(eva, evaReport)).extracting(warning -> warning.get("message"))
                .containsExactly(WARNING_IN_TWO_DAYS.replace("Farola apagada", "Farola de Eva"));
    }

    @Test
    void closeExpired_whenItIsDueAlready_closesWithoutTheWarning() {
        // given (criterio 18): resuelta hace 8 días con el general de 7
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(citizen, null, "8 days");

        // when
        task.closeExpired();

        // then: solo el aviso de "cerrada" de la spec 003, que llega después del commit
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.CLOSED);
        await().atMost(MAX_WAIT).until(() -> messagesOf(citizen, incidentId).size() == 1);
        assertThat(messagesOf(citizen, incidentId)).containsExactly("Tu incidencia «Farola apagada» está cerrada.");
    }

    @Test
    void closeExpired_afterReopeningAndResolvingAgain_warnsAgain() {
        // given (criterio 19): avisada una vez, se reabre y se vuelve a resolver dentro de la ventana de aviso
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(citizen, null, "6 days");
        task.closeExpired();
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, ?, 'RESOLVED', 'REOPENED', 'Sigue apagada', now() - interval '140 hours'),
                       (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Cambiada otra vez', now() - interval '139 hours')""",
                incidentId, citizen, incidentId);

        // when
        task.closeExpired();

        // then: otra resolución, otra clave
        assertThat(warningsOf(citizen, incidentId)).hasSize(2)
                .extracting(warning -> warning.get("event_key")).doesNotHaveDuplicates();
    }

    @Test
    void closeExpired_ownerWithEmail_getsTheWarningByEmailOnlyOnce() {
        // given (criterio 20): el dueño tiene el correo activo
        long citizen = NEXT_USER.incrementAndGet();
        enableEmail(citizen);
        long incidentId = resolvedAgo(citizen, null, "132 hours");

        // when
        task.closeExpired();
        task.closeExpired();

        // then: nace en PENDING, se envía una vez y queda en SENT
        await().atMost(MAX_WAIT).until(() -> "SENT".equals(warningsOf(citizen, incidentId).get(0).get("email_status")));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> sentTo(citizen).size() == 1);
        assertThat(sentTo(citizen).get(0).getText()).contains(WARNING_IN_TWO_DAYS);
    }

    @Test
    void closeExpired_ownerWithoutEmail_getsTheWarningOnlyInTheApp() {
        // given (criterio 20)
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(citizen, null, "132 hours");

        // when
        task.closeExpired();

        // then
        assertThat(warningsOf(citizen, incidentId)).singleElement()
                .satisfies(warning -> assertThat(warning.get("email_status")).isNull());
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> sentTo(citizen).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REOPENED", "CLOSED"})
    @Tag("regression")
    void warn_whenTheCitizenReopensOrConfirmsMeanwhile_createsNoWarning(String newStatus) {
        // given (decisión 8): la tarea ya ha leído el RESOLVED y el ciudadano la reabre o la confirma justo después
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = resolvedAgo(citizen, null, "132 hours");
        long resolvedChangeId = jdbc.queryForObject(
                "select id from status_changes where incident_id = ? and to_status = 'RESOLVED'", Long.class, incidentId);
        Instant taskNow = Instant.now();
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, ?, 'RESOLVED', ?, 'Cambio del ciudadano', now() + interval '1 second')""",
                incidentId, citizen, newStatus);

        // when
        boolean created = warnings.warn(incidentId, resolvedChangeId, 2, taskNow);

        // then
        assertThat(created).isFalse();
        assertThat(warningsOf(citizen, incidentId)).isEmpty();
    }

    // Una categoría activa nueva del catálogo real de identity, con un departamento cualquiera
    private long activeCategory() {
        return jdbc.queryForObject("""
                insert into categories (name, department_id)
                values (?, (select min(id) from departments)) returning id""",
                Long.class, "Categoría de cierre 017-" + NEXT_NAME.incrementAndGet());
    }

    private long categoryWithDeadline(int days) {
        long categoryId = activeCategory();
        setDeadline(categoryId, days);
        return categoryId;
    }

    // El ADMIN fija el plazo con el servicio real
    private void setDeadline(long categoryId, int days) {
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), Role.ADMIN);
        deadlineService.set(categoryId, days);
    }

    // Incidencia del ciudadano en RESOLVED, con su StatusChange IN_PROGRESS -> RESOLVED de hace ese intervalo
    private long resolvedAgo(long reporterId, Long categoryId, String interval) {
        long incidentId = reportOf(reporterId, "Farola apagada", categoryId);
        jdbc.update("update incidents set status = 'RESOLVED' where id = ?", incidentId);
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, 1, 'IN_PROGRESS', 'RESOLVED', 'Farola cambiada', now() - cast(? as interval))""",
                incidentId, interval);
        return incidentId;
    }

    private long reportOf(long reporterId, String title) {
        return reportOf(reporterId, title, null);
    }

    private long reportOf(long reporterId, String title, Long categoryId) {
        LifecycleTestUsers.asUser(currentUserService, reporterId, Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(
                title, null, categoryId, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void merge(long incidentId, long absorbedId) {
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), Role.OPERATOR);
        incidentService.merge(incidentId, absorbedId, "Es la misma", UUID.randomUUID());
    }

    private void enableEmail(long userId) {
        jdbc.update("insert into notification_preferences (user_id, email_enabled, updated_at) values (?, true, now())",
                userId);
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private Map<String, Object> lastChangeOf(long incidentId) {
        return jdbc.queryForMap("""
                select actor_id, to_status, reason from status_changes
                where incident_id = ? order by created_at desc, id desc limit 1""", incidentId);
    }

    private List<Map<String, Object>> warningsOf(long recipientId, long incidentId) {
        return jdbc.queryForList("""
                select message, event_key, email_status from notifications
                where recipient_id = ? and incident_id = ? and event_key like 'AutoCloseWarning:%'
                order by id""", recipientId, incidentId);
    }

    private List<String> messagesOf(long recipientId, long incidentId) {
        return jdbc.queryForList("select message from notifications where recipient_id = ? and incident_id = ?",
                String.class, recipientId, incidentId);
    }

    private List<SimpleMailMessage> sentTo(long userId) {
        return sent.stream().filter(message -> addressOf(userId).equals(message.getTo()[0])).toList();
    }

    private static String addressOf(Long userId) {
        return "usuario-" + userId + "@urbanpulse.test";
    }
}
