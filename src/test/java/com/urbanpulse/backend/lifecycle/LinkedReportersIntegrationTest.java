package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
