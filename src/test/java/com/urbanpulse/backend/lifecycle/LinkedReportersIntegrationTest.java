package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ana y Luis reportan lo mismo y sus reportes se unen en una incidencia (spec lifecycle/029): cada uno la sigue desde su
 * reporte, sin saber nada del otro. Los textos de cada uno son distintos para detectar cualquier mezcla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkedReportersIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transaction;

    @MockitoBean
    private CurrentUserService currentUserService;

    private long ana;
    private long luis;
    private long operator;
    // El reporte de Ana y la incidencia comparten id: es la superviviente
    private long incident;
    private long luisReport;

    @BeforeEach
    void mergeBothReports() {
        ana = user("Ana Ruiz", Role.CITIZEN);
        luis = user("Luis Mora", Role.CITIZEN);
        operator = user("Olga Operadora", Role.OPERATOR);
        incident = reportedBy(ana, "Farola de Ana", "Texto de Ana");
        luisReport = reportedBy(luis, "Farola de Luis", "Texto de Luis");
        as(operator, Role.OPERATOR);
        incidentService.merge(incident, luisReport, "Es la misma", UUID.randomUUID());
    }

    @ParameterizedTest
    @ValueSource(strings = {"confirm", "reopen"})
    void act_fromTheAbsorbedReport_changesTheIncidentAndReturnsTheOwnReport(String action) throws Exception {
        // given (criterio 1)
        setStatus(incident, "RESOLVED");
        as(luis, Role.CITIZEN);

        // when
        MockHttpServletResponse response = act(luisReport, action, "Sigue apagada");

        // then
        String target = action.equals("confirm") ? "CLOSED" : "REOPENED";
        String body = body(response);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(body, "$.id")).isEqualTo((int) luisReport);
        assertThat(JsonPath.<Integer>read(body, "$.reporterId")).isEqualTo((int) luis);
        assertThat(JsonPath.<String>read(body, "$.title")).isEqualTo("Farola de Luis");
        assertThat(JsonPath.<String>read(body, "$.description")).isEqualTo("Texto de Luis");
        assertThat(JsonPath.<String>read(body, "$.status")).isEqualTo(target);
        assertThat(body).doesNotContain("de Ana");
        assertThat(statusOf(incident)).isEqualTo(target);
        assertThat(jdbc.queryForObject("select actor_id from status_changes where incident_id = ?", Long.class,
                incident)).isEqualTo(luis);
        assertThat(changesOf(luisReport)).isZero();
    }

    @Test
    void confirm_fromTheSurvivingReport_stillWorks() throws Exception {
        // given (criterio 1)
        setStatus(incident, "RESOLVED");
        as(ana, Role.CITIZEN);

        // when / then
        assertThat(act(incident, "confirm", null).getStatus()).isEqualTo(200);
        assertThat(statusOf(incident)).isEqualTo("CLOSED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"confirm", "reopen"})
    void act_onAnotherCitizensReport_returns404(String action) throws Exception {
        // given (criterio 3): están en la misma incidencia, pero el 101 es de Ana
        setStatus(incident, "RESOLVED");
        as(luis, Role.CITIZEN);

        // when / then
        assertNotFound(act(incident, action, "Sigue apagada"));
        assertThat(changesOf(incident)).isZero();
    }

    @Test
    void requestInfo_onAnAbsorbedIncident_returns404AndLeavesNoTrace() throws Exception {
        // given (criterio 6)
        as(operator, Role.OPERATOR);

        // when / then
        assertNotFound(act(luisReport, "request-info", "Falta una foto"));
        assertThat(changesOf(luisReport)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'INCIDENT_INFO_REQUESTED' "
                + "and resource_id = ?", Integer.class, luisReport)).isZero();
    }

    @Test
    void historyAndActions_fromTheAbsorbedReport_areThoseOfTheIncident() throws Exception {
        // given (criterio 2)
        change(operator, "IN_PROGRESS", "RESOLVED", "Farola cambiada");
        setStatus(incident, "RESOLVED");
        as(luis, Role.CITIZEN);

        // when
        String history = body(read(luisReport, "status-changes"));
        String actions = body(read(luisReport, "available-actions"));

        // then
        assertThat(JsonPath.<List<String>>read(history, "$.items[*].reason")).containsExactly("Farola cambiada");
        assertThat(JsonPath.<List<Integer>>read(history, "$.items[*].incidentId")).containsExactly((int) luisReport);
        assertThat(JsonPath.<List<String>>read(actions, "$.actions")).containsExactlyInAnyOrder("REOPEN", "CONFIRM");
    }

    @ParameterizedTest
    @ValueSource(strings = {"status-changes", "available-actions"})
    void read_onAnotherCitizensReport_returns404(String resource) throws Exception {
        // given (criterio 3)
        as(luis, Role.CITIZEN);

        // when / then
        assertNotFound(read(incident, resource));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status-changes", "priority-changes", "assignments", "available-actions"})
    void read_asStaff_worksOnTheCurrentIncidentAndReturns404OnTheAbsorbedOne(String resource) throws Exception {
        // given (criterio 4)
        as(operator, Role.OPERATOR);

        // when / then
        assertThat(read(incident, resource).getStatus()).isEqualTo(200);
        assertNotFound(read(luisReport, resource));
    }

    @Test
    void history_withAChangeByAnotherReporter_hidesWhoAndWhyFromTheOther() throws Exception {
        // given (criterio 17)
        change(luis, "RESOLVED", "REOPENED", "Motivo de Luis");

        // when
        as(ana, Role.CITIZEN);
        String seenByAna = body(read(incident, "status-changes"));
        as(luis, Role.CITIZEN);
        String seenByLuis = body(read(luisReport, "status-changes"));

        // then
        assertAnonymousReporter(seenByAna);
        assertThat(JsonPath.<String>read(seenByAna, "$.items[0].reason")).isNull();
        assertThat(JsonPath.<Integer>read(seenByAna, "$.items[0].incidentId")).isEqualTo((int) incident);
        assertThat(seenByAna).doesNotContain("Luis");
        assertThat(JsonPath.<String>read(seenByLuis, "$.items[0].actor.type")).isEqualTo("SELF");
        assertThat(JsonPath.<String>read(seenByLuis, "$.items[0].reason")).isEqualTo("Motivo de Luis");
    }

    @Test
    void history_afterSplittingWhoReopened_neverNamesThatCitizen() throws Exception {
        // given (criterio 18): Ana reabrió y después su reporte se separa
        change(ana, "RESOLVED", "REOPENED", "Motivo de Ana");
        as(operator, Role.OPERATOR);
        incidentService.split(incident, incident, "No es la misma", UUID.randomUUID());

        // when
        String seenByOperator = body(read(incident, "status-changes"));
        as(luis, Role.CITIZEN);
        String seenByLuis = body(read(luisReport, "status-changes"));
        as(ana, Role.CITIZEN);
        String seenByAna = body(read(incident, "status-changes"));

        // then
        assertAnonymousReporter(seenByOperator);
        assertThat(JsonPath.<String>read(seenByOperator, "$.items[0].reason")).isEqualTo("Motivo de Ana");
        assertAnonymousReporter(seenByLuis);
        assertThat(seenByLuis).doesNotContain("Ana");
        // Y la separada empieza sin historial (criterio 16)
        assertThat(JsonPath.<List<Object>>read(seenByAna, "$.items")).isEmpty();
    }

    @Test
    void statusChangedByStaff_notifiesEachReporterWithTheirOwnReport() throws Exception {
        // given (criterio 7)
        as(operator, Role.OPERATOR);

        // when
        act(incident, "validate", "Datos completos");

        // then: cada uno abre el enlace de su aviso
        awaitNotices(ana, "Tu incidencia «Farola de Ana» está validada.");
        awaitNotices(luis, "Tu incidencia «Farola de Luis» está validada.");
        assertThat(linksOf(ana)).containsExactly(incident);
        assertThat(linksOf(luis)).containsExactly(luisReport);
        as(luis, Role.CITIZEN);
        assertThat(mvc.perform(get("/api/v1/incidents/{id}", luisReport)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"confirm", "reopen"})
    void changedByAReporter_notifiesTheOtherWithoutSayingWho(String action) throws Exception {
        // given (criterio 8)
        setStatus(incident, "RESOLVED");
        as(luis, Role.CITIZEN);

        // when
        act(luisReport, action, "Motivo de Luis");

        // then
        awaitNotices(ana, "Tu incidencia «Farola de Ana» está "
                + (action.equals("confirm") ? "cerrada." : "reabierta."));
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> noticesOf(luis).isEmpty());
    }

    @Test
    void informationRequested_notifiesBothAndTheAnswerOfEitherNotifiesTheOperator() throws Exception {
        // given (criterio 9)
        as(operator, Role.OPERATOR);
        act(incident, "request-info", "Falta una foto");
        awaitNotices(ana, "Te piden más información sobre tu incidencia «Farola de Ana»: Falta una foto");
        awaitNotices(luis, "Te piden más información sobre tu incidencia «Farola de Luis»: Falta una foto");

        // when: comentan el personal y los dos ciudadanos
        comment(incident, "Lo miro yo");
        as(luis, Role.CITIZEN);
        comment(luisReport, "Respuesta de Luis");
        as(ana, Role.CITIZEN);
        comment(incident, "Respuesta de Ana");

        // then: dos avisos al operador, uno por ciudadano
        String answered = "El ciudadano ha respondido a tu solicitud de información sobre la incidencia "
                + "«Farola de Ana».";
        awaitNotices(operator, answered, answered);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2))
                .until(() -> noticesOf(operator).size() == 2);
    }

    @Test
    void reporterWithTwoReports_getsOneNoticeWithTheLowestId() throws Exception {
        // given (criterio 11): Luis reporta otra vez y también se une
        long second = reportedBy(luis, "Otra de Luis", "Otro texto de Luis");
        as(operator, Role.OPERATOR);
        incidentService.merge(incident, second, "Es la misma", UUID.randomUUID());

        // when
        act(incident, "validate", "Datos completos");

        // then
        awaitNotices(ana, "Tu incidencia «Farola de Ana» está validada.");
        awaitNotices(luis, "Tu incidencia «Farola de Luis» está validada.");
        assertThat(linksOf(luis)).containsExactly(luisReport);
    }

    @Test
    void split_notifiesOnlyWhoLeavesAndThenEachIncidentNotifiesItsOwn() throws Exception {
        // given (criterios 14 y 15)
        as(operator, Role.OPERATOR);

        // when
        incidentService.split(incident, incident, "Motivo del operador", UUID.randomUUID());

        // then: el aviso no lleva el motivo ni habla de otros reportes
        String separated = "Tu incidencia «Farola de Ana» se tramita ahora por separado y vuelve a estar registrada. "
                + "La revisaremos de nuevo.";
        awaitNotices(ana, separated);
        assertThat(linksOf(ana)).containsExactly(incident);

        // when: cambian la nueva y la de origen
        long newIncident = jdbc.queryForObject("select incident_id from reports where id = ?", Long.class, incident);
        act(newIncident, "validate", "Datos completos");
        act(incident, "reject", "No procede");

        // then
        awaitNotices(ana, separated, "Tu incidencia «Farola de Ana» está validada.");
        awaitNotices(luis, "Tu incidencia «Farola de Luis» está rechazada.");
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2))
                .until(() -> noticesOf(ana).size() == 2 && noticesOf(luis).size() == 1);
        assertThat(linksOf(ana)).containsOnly(incident);
    }

    @Test
    void split_deliveredTwice_notifiesOnce() {
        // given (criterio 12)
        as(operator, Role.OPERATOR);
        incidentService.split(incident, incident, "No es la misma", UUID.randomUUID());
        await().atMost(Duration.ofSeconds(10)).until(() -> noticesOf(ana).size() == 1);
        long newIncident = jdbc.queryForObject("select incident_id from reports where id = ?", Long.class, incident);

        // when
        transaction.executeWithoutResult(status -> events.publishEvent(new IncidentReportSplit(incident,
                UUID.randomUUID(), newIncident, UUID.randomUUID(), incident, ana, operator, Instant.now())));

        // then
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> noticesOf(ana).size() == 1);
    }

    @Test
    void nothingOfOneReporterReachesTheOther() throws Exception {
        // given (criterio 19): pasa de todo, con textos y motivos distintos
        as(operator, Role.OPERATOR);
        act(incident, "request-info", "Falta una foto");
        awaitNotices(luis, "Te piden más información sobre tu incidencia «Farola de Luis»: Falta una foto");
        setStatus(incident, "RESOLVED");
        as(luis, Role.CITIZEN);
        String luisSees = body(act(luisReport, "reopen", "Motivo de Luis"));
        await().atMost(Duration.ofSeconds(10)).until(() -> noticesOf(ana).size() == 2);
        setStatus(incident, "RESOLVED");
        as(ana, Role.CITIZEN);
        String anaSees = body(act(incident, "reopen", "Motivo de Ana"));
        await().atMost(Duration.ofSeconds(10)).until(() -> noticesOf(luis).size() == 2);

        // when: cada uno lee todo lo suyo
        anaSees += everythingOf(incident);
        as(luis, Role.CITIZEN);
        luisSees += everythingOf(luisReport);

        // then
        assertThat(anaSees).contains("Ana").doesNotContain("Luis").doesNotContain("\"reporterId\":" + luis);
        assertThat(luisSees).contains("Luis").doesNotContain("Ana").doesNotContain("\"reporterId\":" + ana);
    }

    // Lo que ve quien está en sesión: detalle, historial, acciones y avisos
    private String everythingOf(long reportId) throws Exception {
        return body(mvc.perform(get("/api/v1/incidents/{id}", reportId)).andReturn().getResponse())
                + body(read(reportId, "status-changes")) + body(read(reportId, "available-actions"))
                + body(mvc.perform(get("/api/v1/notifications")).andReturn().getResponse());
    }

    private static void assertAnonymousReporter(String history) {
        assertThat(JsonPath.<Map<String, Object>>read(history, "$.items[0].actor"))
                .containsEntry("type", "REPORTER").containsEntry("name", null).containsEntry("role", null);
    }

    private void as(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private MockHttpServletResponse act(long id, String action, String reason) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/v1/incidents/{id}:" + action, id);
        if (reason != null && !action.equals("confirm")) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}");
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse read(long id, String resource) throws Exception {
        return mvc.perform(get("/api/v1/incidents/{id}/" + resource, id)).andReturn().getResponse();
    }

    private void comment(long id, String text) throws Exception {
        assertThat(mvc.perform(post("/api/v1/incidents/{id}/comments", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"" + text + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(201);
    }

    // Los avisos se crean en otro hilo después del commit
    private void awaitNotices(long recipient, String... messages) {
        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(noticesOf(recipient)).containsExactlyInAnyOrder(messages));
    }

    private List<String> noticesOf(long recipient) {
        return jdbc.queryForList("select message from notifications where recipient_id = ? order by id", String.class,
                recipient);
    }

    private List<Long> linksOf(long recipient) {
        return jdbc.queryForList("select incident_id from notifications where recipient_id = ? order by id",
                Long.class, recipient);
    }

    private static String body(MockHttpServletResponse response) throws Exception {
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    private static void assertNotFound(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(body(response), "$.code")).isEqualTo("INCIDENT_NOT_FOUND");
    }

    private long reportedBy(long citizen, String title, String description) {
        as(citizen, Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(title, description, null, 36.7196, -4.4214,
                LocationSource.MAP, null)).id();
    }

    private void change(long actorId, String from, String to, String reason) {
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, ?, ?, ?, ?, now())""", incident, actorId, from, to, reason);
    }

    private void setStatus(long incidentId, String status) {
        jdbc.update("update incidents set status = ? where id = ?", status, incidentId);
    }

    private String statusOf(long incidentId) {
        return jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId);
    }

    private int changesOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from status_changes where incident_id = ?", Integer.class,
                incidentId);
    }

    private long user(String fullName, Role role) {
        return LifecycleTestUsers.create(jdbc, fullName, role);
    }
}
