package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.notification.IncidentReturned;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Devolver una incidencia en curso de punta a punta (spec lifecycle/027, criterios 7 a 12): HTTP, asignaciones, avisos y
 * auditoría, contra PostgreSQL. La concurrencia está en AssignmentConcurrencyIntegrationTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReturnIncidentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(27_000);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String REASON = "Falta una pieza";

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

    private final List<Long> technicians = new ArrayList<>();
    private final List<Long> departments = new ArrayList<>();

    private long department;
    private long operator;
    private long citizen;
    private long technician;
    private long colleague;
    private long incidentId;

    @BeforeEach
    void startIncident() throws Exception {
        department = department();
        operator = NEXT_USER.incrementAndGet();
        technician = technicianOf(department);
        colleague = technicianOf(department);
        incidentId = report();
        jdbc.update("update incidents set status = 'VALIDATED' where id = ?", incidentId);
        as(operator, Role.OPERATOR);
        assertThat(status(mvc.perform(post("/api/v1/incidents/{id}:assign", incidentId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"departmentId\":" + department
                        + ",\"technicianId\":" + technician + ",\"reason\":\"Es de alumbrado\"}")).andReturn()))
                .isEqualTo(200);
        as(technician, Role.TECHNICIAN);
        assertThat(status(start())).isEqualTo(200);
    }

    @AfterEach
    void cleanUp() {
        technicians.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        departments.forEach(id -> jdbc.update("delete from departments where id = ?", id));
        technicians.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @Test
    void return_byWhoStartedIt_goesBackToItsDepartmentWithoutTechnicianAndIsAudited() throws Exception {
        // when (criterio 7)
        MvcResult result = action("return", REASON);

        // then
        assertThat(status(result)).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.status")).isEqualTo("ASSIGNED");
        List<Map<String, Object>> assignments = assignments();
        assertThat(assignments).hasSize(2);
        assertThat(assignments.get(0)).containsEntry("technician_id", technician);
        assertThat(assignments.get(0).get("ended_at")).isEqualTo(assignments.get(1).get("started_at"));
        assertThat(assignments.get(1)).containsEntry("department_id", department)
                .containsEntry("assigned_by", operator).containsEntry("technician_id", null)
                .containsEntry("designated_technician_id", null).containsEntry("designated_team_id", null)
                .containsEntry("ended_at", null);
        // criterio 22
        await().atMost(MAX_WAIT).untilAsserted(() -> assertThat(jdbc.queryForList("""
                select actor_id, detail, from_status, to_status from audit_logs
                where action = 'INCIDENT_RETURNED' and resource_id = ?""", incidentId)).singleElement()
                .satisfies(audit -> assertThat(audit).containsEntry("actor_id", technician)
                        .containsEntry("detail", "Motivo: " + REASON).containsEntry("from_status", "IN_PROGRESS")
                        .containsEntry("to_status", "ASSIGNED")));
    }

    @Test
    void afterReturning_cannotContributeNorResolve_andCanStartItAgain() throws Exception {
        // given (criterio 12)
        assertThat(status(action("return", REASON))).isEqualTo(200);

        // when / then
        assertThat(status(mvc.perform(post("/api/v1/incidents/{id}/comments", incidentId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Hola\"}")).andReturn())).isEqualTo(403);
        assertThat(status(action("resolve", "Farola cambiada"))).isEqualTo(409);
        assertThat(status(action("return", REASON))).isEqualTo(409);
        assertThat(status(start())).isEqualTo(200);
        assertThat(assignments().get(1)).containsEntry("technician_id", technician).containsEntry("ended_at", null);
    }

    @Test
    void returningTwice_notifiesTheSameOperatorEachTimeAndNoTechnician() throws Exception {
        // given (criterios 10 y 11): el aviso de la asignación inicial ya ha llegado
        await().atMost(MAX_WAIT).until(() -> notices(technician) == 1);

        // when
        assertThat(status(action("return", REASON))).isEqualTo(200);
        assertThat(status(start())).isEqualTo(200);
        assertThat(status(action("return", REASON))).isEqualTo(200);

        // then
        await().atMost(MAX_WAIT).until(() -> notices(operator) == 2);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> notices(operator) == 2
                && notices(technician) == 1 && notices(colleague) == 0);
    }

    @Test
    void return_tellsTheCitizenItIsAssignedAndReachesTheReports() throws Exception {
        // given: el aviso de la asignación inicial ya ha llegado
        await().atMost(MAX_WAIT).until(() -> assignedNoticesOfTheCitizen() == 1);

        // when
        assertThat(status(action("return", REASON))).isEqualTo(200);

        // then (criterio 23): el ciudadano recibe "está asignada" y el panel conserva el departamento
        await().atMost(MAX_WAIT).until(() -> assignedNoticesOfTheCitizen() == 2);
        await().atMost(MAX_WAIT).untilAsserted(() -> assertThat(jdbc.queryForMap(
                "select status, department_id from incident_facts where incident_id = ?", incidentId))
                .containsEntry("status", "ASSIGNED").containsEntry("department_id", department));
    }

    @Test
    void reject_afterReturning_notifiesTheWholeDepartment() throws Exception {
        // given (criterio 5): devuelta, sin técnico ni equipo, así que le toca a todo el departamento
        await().atMost(MAX_WAIT).until(() -> notices(technician) == 1);
        assertThat(status(action("return", REASON))).isEqualTo(200);

        // when
        as(operator, Role.OPERATOR);
        assertThat(status(action("reject", "Es privada"))).isEqualTo(200);

        // then
        await().atMost(MAX_WAIT).until(() -> notices(technician) == 2 && notices(colleague) == 1);
        assertThat(jdbc.queryForObject("select message from notifications where recipient_id = ?", String.class,
                colleague)).isEqualTo("Se ha rechazado la incidencia «Farola apagada», que tenías asignada");
    }

    @Test
    void returnedEvent_repeated_doesNotDuplicateTheNotice() {
        // given (criterio 10)
        IncidentReturned event = new IncidentReturned(incidentId, operator, Instant.now());

        // when
        for (int delivery = 0; delivery < 2; delivery++) {
            new TransactionTemplate(transactionManager).executeWithoutResult(tx -> events.publishEvent(event));
        }

        // then
        await().atMost(MAX_WAIT).until(() -> notices(operator) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> notices(operator) == 1);
    }

    @ParameterizedTest
    @CsvSource({"ASSIGNED", "RESOLVED", "REOPENED", "CLOSED", "REJECTED"})
    void return_outsideInProgress_returns409AndChangesNothing(String status) throws Exception {
        // given (criterio 8): la empezó y la ve, pero ya no está en curso
        jdbc.update("update incidents set status = ? where id = ?", status, incidentId);

        // when
        MvcResult result = action("return", REASON);

        // then
        assertThat(status(result)).isEqualTo(409);
        assertThat(codeOf(result)).isEqualTo("INVALID_STATUS_TRANSITION");
        assertNothingReturned(status);
    }

    @Test
    void return_aValidatedOneThatTheTechnicianCannotSee_returns404() throws Exception {
        // given (criterio 8)
        jdbc.update("update incidents set status = 'VALIDATED' where id = ?", incidentId);
        jdbc.update("update assignments set ended_at = now() where incident_id = ?", incidentId);

        // when / then
        assertThat(status(action("return", REASON))).isEqualTo(404);
        assertNothingReturned("VALIDATED");
    }

    @Test
    void return_byAnyoneElse_isRejectedAndChangesNothing() throws Exception {
        // given (criterio 9)
        long stranger = technicianOf(department());

        // when / then
        as(colleague, Role.TECHNICIAN);
        assertThat(status(action("return", REASON))).isEqualTo(403);
        as(stranger, Role.TECHNICIAN);
        assertThat(status(action("return", REASON))).isEqualTo(404);
        for (Role role : List.of(Role.OPERATOR, Role.ADMIN, Role.CITIZEN, Role.AUDITOR)) {
            as(operator, role);
            assertThat(status(action("return", REASON))).as(role.name()).isEqualTo(403);
        }
        as(technician, Role.TECHNICIAN);
        assertThat(status(action("return", " "))).isEqualTo(422);
        assertNothingReturned("IN_PROGRESS");
    }

    private void assertNothingReturned(String status) {
        assertThat(jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId))
                .isEqualTo(status);
        assertThat(assignments()).hasSize(1);
    }

    private long report() {
        citizen = NEXT_USER.incrementAndGet();
        when(currentUserService.currentUserId()).thenReturn(citizen);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private void as(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private MvcResult start() throws Exception {
        return mvc.perform(post("/api/v1/incidents/{id}:start", incidentId)).andReturn();
    }

    private MvcResult action(String action, String reason) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":" + action)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}")).andReturn();
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    // De la más antigua a la más reciente
    private List<Map<String, Object>> assignments() {
        return jdbc.queryForList("select * from assignments where incident_id = ? order by id", incidentId);
    }

    private int notices(long recipientId) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ? and incident_id = ?",
                Integer.class, recipientId, incidentId);
    }

    private int assignedNoticesOfTheCitizen() {
        return jdbc.queryForObject("""
                select count(*) from notifications
                where recipient_id = ? and incident_id = ? and message like '%está asignada%'""",
                Integer.class, citizen, incidentId);
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 027 " + System.nanoTime());
        departments.add(id);
        return id;
    }

    private long technicianOf(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-027-" + System.nanoTime() + "@test.urbanpulse.dev", "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        technicians.add(id);
        return id;
    }
}
