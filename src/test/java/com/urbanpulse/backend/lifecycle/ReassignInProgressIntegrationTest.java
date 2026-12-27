package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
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
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Reasignar una incidencia en curso de punta a punta (spec lifecycle/018, criterio 24): HTTP, asignaciones, historial,
 * :resolve del técnico anterior, :start del nuevo, avisos y métrica, con el UserDirectory real contra PostgreSQL.
 * Técnicos y departamentos se insertan con SQL; solo el usuario actual está simulado, como en el resto de lifecycle.
 * Los avisos llegan en otro hilo después del commit: se espera con Awaitility. El caso concurrente (criterio 8) está en
 * AssignmentConcurrencyIntegrationTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReassignInProgressIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(18_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String REASON = "El técnico está de baja";
    private static final String WITHDRAWN = "Se te ha retirado la incidencia «Farola apagada»: ya no la tienes asignada";
    private static final String TO_DEPARTMENT = "Nueva incidencia asignada a tu departamento: «Farola apagada»";
    private static final String TO_YOU = "Se te ha asignado la incidencia: «Farola apagada»";
    private static final String CITIZEN_ASSIGNED = "Tu incidencia «Farola apagada» está asignada.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MeterRegistry registry;

    @MockitoBean
    private CurrentUserService currentUserService;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdUsers.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        createdDepartments.forEach(id -> jdbc.update("delete from departments where id = ?", id));
        createdUsers.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @Test
    void reassignToAnotherDepartment_previousTechnicianGets409_newOneStartsAndResolves() throws Exception {
        // given: empezada por T1 en A; T2 es de B
        long departmentA = department();
        long departmentB = department();
        long first = technicianIn(departmentA);
        long second = technicianIn(departmentB);
        Started started = startedBy(first, departmentA);
        long incidentId = started.incidentId();
        long operator = asOperator();
        double assignedBefore = assignedCount();

        // when (criterio 1)
        MvcResult reassigned = assign(incidentId, departmentB, null);

        // then: vuelve a ASSIGNED, la de A cerrada con T1 y una activa de B sin técnico
        assertThat(reassigned.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(reassigned.getResponse().getContentAsString(), "$.status")).isEqualTo("ASSIGNED");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(assignedCount() - assignedBefore).isEqualTo(1.0);
        List<Map<String, Object>> assignments = assignmentsOf(incidentId);
        assertThat(assignments).hasSize(2);
        assertThat(assignments.get(0)).containsEntry("department_id", departmentA).containsEntry("technician_id", first);
        assertThat(assignments.get(0).get("ended_at")).isNotNull();
        assertThat(assignments.get(1)).containsEntry("department_id", departmentB).containsEntry("technician_id", null)
                .containsEntry("ended_at", null);

        // then: el historial por la API (criterio 4)
        String history = getJson("/api/v1/incidents/" + incidentId + "/assignments");
        assertThat(JsonPath.<List<Object>>read(history, "$.items")).hasSize(2);
        assertThat(JsonPath.<String>read(history, "$.items[1].acceptedByName")).isEqualTo("Técnico de prueba");
        assertThat(JsonPath.<Object>read(history, "$.items[0].acceptedByName")).isNull();
        assertThat(history).doesNotContain("technicianId", "assignedBy");
        String changes = getJson("/api/v1/incidents/" + incidentId + "/status-changes");
        assertThat(JsonPath.<String>read(changes, "$.items[0].fromStatus")).isEqualTo("IN_PROGRESS");
        assertThat(JsonPath.<String>read(changes, "$.items[0].toStatus")).isEqualTo("ASSIGNED");
        assertThat(JsonPath.<String>read(changes, "$.items[0].reason")).isEqualTo(REASON);
        assertThat(JsonPath.<String>read(changes, "$.items[0].actor.type")).isEqualTo("SELF");
        assertThat(jdbc.queryForObject("""
                select actor_id from status_changes where incident_id = ?
                order by created_at desc, id desc limit 1""", Long.class, incidentId)).isEqualTo(operator);

        // then: avisos de retirada a T1, de asignación a T2 y de "asignada" al ciudadano (criterios 15 y 18)
        await().atMost(MAX_WAIT).until(() -> notices(first, incidentId, WITHDRAWN) == 1
                && notices(second, incidentId, TO_DEPARTMENT) == 1
                && notices(started.reporterId(), incidentId, CITIZEN_ASSIGNED) == 2);
        await().atMost(MAX_WAIT).untilAsserted(() -> assertThat(audit(incidentId))
                .contains("IN_PROGRESS-ASSIGNED", "Técnico anterior: " + first, REASON));

        // when / then: T1 ya no la resuelve (criterio 6); es de otro departamento, así que 404 (spec 023)
        asUser(first, Role.TECHNICIAN);
        MvcResult byFirst = action(incidentId, "resolve", "Farola cambiada");
        assertThat(byFirst.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(byFirst)).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);

        // when / then: T2 la empieza y la resuelve
        asUser(second, Role.TECHNICIAN);
        assertThat(action(incidentId, "start", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(action(incidentId, "resolve", "Farola cambiada").getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void reassignToTheSameDepartment_previousTechnicianGetsBothNoticesAndCanStartAgain() throws Exception {
        // given: empezada por T1 en A (criterios 3 y 17)
        long departmentA = department();
        long first = technicianIn(departmentA);
        long incidentId = startedBy(first, departmentA).incidentId();
        asOperator();

        // when
        assertThat(assign(incidentId, departmentA, null).getResponse().getStatus()).isEqualTo(200);

        // then: un aviso de cada, retirada y asignación al departamento
        await().atMost(MAX_WAIT).until(() -> notices(first, incidentId, WITHDRAWN) == 1
                && notices(first, incidentId, TO_DEPARTMENT) == 2);
        assertThat(activeAssignments(incidentId)).isEqualTo(1);

        // when / then: cualquier técnico del departamento la empieza, también T1
        asUser(first, Role.TECHNICIAN);
        assertThat(action(incidentId, "start", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void reassignDesignatingTheSameTechnician_onlyTheAssignmentNotice() throws Exception {
        // given: empezada por T1 en A (criterio 17 y decisión 3)
        long departmentA = department();
        long first = technicianIn(departmentA);
        long incidentId = startedBy(first, departmentA).incidentId();
        asOperator();

        // when
        assertThat(assign(incidentId, departmentA, "\"technicianId\":" + first).getResponse().getStatus()).isEqualTo(200);

        // then: el aviso de asignación y ninguno de retirada
        await().atMost(MAX_WAIT).until(() -> notices(first, incidentId, TO_YOU) == 1);
        assertThat(notices(first, incidentId, WITHDRAWN)).isZero();
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
    }

    @Test
    void reassignToTechnicianOfAnotherDepartment_returns422AndKeepsTheStartedAssignment() throws Exception {
        // given (criterio 10)
        long departmentA = department();
        long departmentB = department();
        long first = technicianIn(departmentA);
        long ofA = technicianIn(departmentA);
        long incidentId = startedBy(first, departmentA).incidentId();
        asOperator();

        // when
        MvcResult result = assign(incidentId, departmentB, "\"technicianId\":" + ofA);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("INVALID_TECHNICIAN");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(assignmentsOf(incidentId)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("technician_id", first).containsEntry("ended_at", null));
    }

    @Test
    void reassignInProgress_withoutOperatorRole_returns403AndChangesNothing() throws Exception {
        // given (criterio 9): también T1
        long departmentA = department();
        long first = technicianIn(departmentA);
        long incidentId = startedBy(first, departmentA).incidentId();

        for (Role role : List.of(Role.TECHNICIAN, Role.CITIZEN, Role.ADMIN, Role.AUDITOR)) {
            asUser(role == Role.TECHNICIAN ? first : NEXT_USER.incrementAndGet(), role);

            // when
            MvcResult result = assign(incidentId, departmentA, null);

            // then
            assertThat(result.getResponse().getStatus()).as(role.name()).isEqualTo(403);
            assertThat(codeOf(result)).isEqualTo("FORBIDDEN");
        }
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(assignmentsOf(incidentId)).hasSize(1);
    }

    private record Started(long incidentId, long reporterId) {
    }

    // Incidencia validada, asignada a departmentId y empezada por technicianId
    private Started startedBy(long technicianId, long departmentId) throws Exception {
        long reporterId = NEXT_USER.incrementAndGet();
        when(currentUserService.currentUserId()).thenReturn(reporterId);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", IncidentStatus.VALIDATED.name(), incidentId);
        asOperator();
        assertThat(assign(incidentId, departmentId, null).getResponse().getStatus()).isEqualTo(200);
        asUser(technicianId, Role.TECHNICIAN);
        assertThat(action(incidentId, "start", null).getResponse().getStatus()).isEqualTo(200);
        return new Started(incidentId, reporterId);
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 018 " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-018-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        createdUsers.add(id);
        return id;
    }

    private long asOperator() {
        long id = NEXT_USER.incrementAndGet();
        asUser(id, Role.OPERATOR);
        return id;
    }

    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    // designation: el fragmento JSON del técnico, o null para asignar a todo el departamento
    private MvcResult assign(long incidentId, long departmentId, String designation) throws Exception {
        String extra = designation == null ? "" : "," + designation;
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":assign").contentType(MediaType.APPLICATION_JSON)
                .content("{\"departmentId\":" + departmentId + extra + ",\"reason\":\"" + REASON + "\"}")).andReturn();
    }

    // note: la nota de :resolve, o null para las acciones sin cuerpo
    private MvcResult action(long incidentId, String action, String note) throws Exception {
        var request = post("/api/v1/incidents/" + incidentId + ":" + action);
        if (note != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + note + "\"}");
        }
        return mvc.perform(request).andReturn();
    }

    private String getJson(String path) throws Exception {
        MvcResult result = mvc.perform(get(path)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    // Asignaciones de la incidencia, de la más antigua a la más reciente
    private List<Map<String, Object>> assignmentsOf(long incidentId) {
        return jdbc.queryForList("""
                select department_id, technician_id, ended_at from assignments
                where incident_id = ? order by started_at, id""", incidentId);
    }

    private int activeAssignments(long incidentId) {
        return jdbc.queryForObject("select count(*) from assignments where incident_id = ? and ended_at is null",
                Integer.class, incidentId);
    }

    private int notices(long recipientId, long incidentId, String message) {
        return jdbc.queryForObject("""
                select count(*) from notifications where recipient_id = ? and incident_id = ? and message = ?""",
                Integer.class, recipientId, incidentId, message);
    }

    // Detalle de la última entrada de auditoría INCIDENT_ASSIGNED de la incidencia
    private String audit(long incidentId) {
        return jdbc.queryForList("""
                select concat(from_status, '-', to_status, ' ', detail) from audit_logs where action = 'INCIDENT_ASSIGNED' and resource_id = ?
                order by id desc limit 1""", String.class, incidentId).stream().findFirst().orElse("");
    }

    private double assignedCount() {
        return registry.get("incident.status.changes").tag("to_status", "ASSIGNED").counter().count();
    }
}
