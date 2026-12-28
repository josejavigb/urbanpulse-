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
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Técnicos limitados a sus departamentos de punta a punta (spec lifecycle/010, criterios 1, 2, 5, 10, 12, 16 y 23):
 * HTTP, asignación, avisos a los técnicos y :start, con el UserDirectory real de identity contra PostgreSQL. Los
 * técnicos, sus departamentos y user_departments se insertan con SQL; solo el usuario actual está simulado, como en el
 * resto de lifecycle. Los avisos llegan en otro hilo después del commit: se espera con Awaitility.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class TechnicianDepartmentScopeIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(13_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String REASON = "Es de alumbrado";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private ApplicationEventPublisher publisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void assign_notifiesTheTechniciansOfTheDepartment_thenOnlyOneOfThemCanStart() throws Exception {
        // given: dos técnicos en A y uno en B
        long departmentA = department();
        long departmentB = department();
        long technicianA1 = technicianIn(departmentA);
        long technicianA2 = technicianIn(departmentA);
        long technicianB = technicianIn(departmentB);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);

        // when: el operador asigna a A
        int assigned = assign(incidentId, departmentA).getResponse().getStatus();

        // then: avisos a los técnicos de A y a nadie más (criterio 12)
        assertThat(assigned).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> noticesOf(technicianA1, incidentId) == 1
                && noticesOf(technicianA2, incidentId) == 1);
        assertThat(noticesOf(technicianB, incidentId)).isZero();

        // when: un técnico de B intenta empezarla (criterio 2)
        asUser(technicianB, Role.TECHNICIAN);
        MvcResult byOtherDepartment = start(incidentId);

        // then: 404 (spec 023) y nada cambia
        assertThat(byOtherDepartment.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(byOtherDepartment)).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(activeAssignmentOf(incidentId).get("technician_id")).isNull();
        assertThat(changesOf(incidentId)).isEqualTo(1);
        assertThat(startedEventsOf(incidentId)).isZero();

        // when: un técnico de A la empieza (criterio 1)
        asUser(technicianA1, Role.TECHNICIAN);
        int byTheDepartment = start(incidentId).getResponse().getStatus();

        // then
        assertThat(byTheDepartment).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("technician_id", technicianA1);
        assertThat(startedEventsOf(incidentId)).isEqualTo(1);
    }

    @Test
    void reassign_notifiesOnlyTheNewDepartment() throws Exception {
        // given (criterios 10 y 16): asignada a A, con sus avisos ya entregados
        long departmentA = department();
        long departmentB = department();
        long technicianA = technicianIn(departmentA);
        long technicianB = technicianIn(departmentB);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assign(incidentId, departmentA);
        await().atMost(MAX_WAIT).until(() -> noticesOf(technicianA, incidentId) == 1);

        // when: se reasigna a B
        int reassigned = assign(incidentId, departmentB).getResponse().getStatus();

        // then: el técnico de B recibe el aviso y el de A no recibe otro
        assertThat(reassigned).isEqualTo(200);
        await().atMost(MAX_WAIT).until(() -> noticesOf(technicianB, incidentId) == 1);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2))
                .until(() -> noticesOf(technicianA, incidentId) == 1);
    }

    @Test
    void start_departmentOutOfService_returns404UntilReassigned() throws Exception {
        // given (criterio 5): asignada a A, y A se da de baja
        long departmentA = department();
        long departmentC = department();
        long technicianA = technicianIn(departmentA);
        long technicianC = technicianIn(departmentC);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        long operator = NEXT_USER.incrementAndGet();
        asUser(operator, Role.OPERATOR);
        assign(incidentId, departmentA);
        jdbc.update("update departments set active = false where id = ?", departmentA);

        // when
        asUser(technicianA, Role.TECHNICIAN);
        MvcResult whileOutOfService = start(incidentId);
        asUser(operator, Role.OPERATOR);
        int reassigned = assign(incidentId, departmentC).getResponse().getStatus();
        asUser(technicianC, Role.TECHNICIAN);
        int afterReassign = start(incidentId).getResponse().getStatus();

        // then
        assertThat(whileOutOfService.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(whileOutOfService)).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(reassigned).isEqualTo(200);
        assertThat(afterReassign).isEqualTo(200);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("department_id", departmentC)
                .containsEntry("technician_id", technicianC);
    }

    @Test
    void incidentAssigned_toADepartmentOutOfServiceWhenProcessed_notifiesNobody() {
        // given (criterio 15): el departamento tiene un técnico, pero está de baja cuando se procesa el evento
        long department = department();
        long technician = technicianIn(department);
        long incidentId = incidentIn(IncidentStatus.ASSIGNED);
        jdbc.update("update departments set active = false where id = ?", department);

        // when
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                publisher.publishEvent(new IncidentAssigned(incidentId, department, Instant.now(), null, null)));

        // then: identity no da técnicos de un departamento de baja; durante un rato no aparece ningún aviso
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(3))
                .until(() -> noticesOf(technician, incidentId) == 0);
    }

    @Tag("regression")
    @ParameterizedTest
    @EnumSource(IncidentStatus.class)
    void startAndResolve_technicianOfAnotherDepartment_return404InAnyState(IncidentStatus status) throws Exception {
        // given (spec 023, criterio 15): de A, con asignación salvo en los estados que no la tienen
        long departmentA = department();
        long technicianB = technicianIn(department());
        long incidentId = incidentIn(status);
        if (!List.of(IncidentStatus.REPORTED, IncidentStatus.VALIDATED, IncidentStatus.REJECTED).contains(status)) {
            jdbc.update("""
                    insert into assignments (incident_id, department_id, assigned_by, started_at)
                    values (?, ?, 1, now())""", incidentId, departmentA);
        }
        List<Map<String, Object>> assignments = assignmentsOf(incidentId);
        asUser(technicianB, Role.TECHNICIAN);

        // when
        MvcResult started = start(incidentId);
        MvcResult resolved = resolve(incidentId);

        // then
        for (MvcResult result : List.of(started, resolved)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_FOUND");
        }
        assertThat(statusOf(incidentId)).isEqualTo(status);
        assertThat(changesOf(incidentId)).isZero();
        assertThat(assignmentsOf(incidentId)).isEqualTo(assignments);
    }

    @Tag("regression")
    @Test
    void resolve_byTheTechnicianWhoStartedAndLeftTheDepartment_returns404() throws Exception {
        // given (spec 023, criterio 16): la empezó y después sale del departamento
        long department = department();
        long technician = technicianIn(department);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assign(incidentId, department);
        asUser(technician, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
        List<Map<String, Object>> assignments = assignmentsOf(incidentId);
        jdbc.update("delete from user_departments where user_id = ?", technician);

        // when
        MvcResult result = resolve(incidentId);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(changesOf(incidentId)).isEqualTo(2);
        assertThat(assignmentsOf(incidentId)).isEqualTo(assignments);
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 010 " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-010-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        createdUsers.add(id);
        return id;
    }

    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private long incidentIn(IncidentStatus status) {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        return incidentId;
    }

    private MvcResult assign(long incidentId, long departmentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":assign").contentType(MediaType.APPLICATION_JSON)
                .content("{\"departmentId\":" + departmentId + ",\"reason\":\"" + REASON + "\"}")).andReturn();
    }

    private MvcResult start(long incidentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":start")).andReturn();
    }

    private MvcResult resolve(long incidentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":resolve")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Farola cambiada\"}")).andReturn();
    }

    private List<Map<String, Object>> assignmentsOf(long incidentId) {
        return jdbc.queryForList("select * from assignments where incident_id = ? order by id", incidentId);
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private Map<String, Object> activeAssignmentOf(long incidentId) {
        return jdbc.queryForMap(
                "select department_id, technician_id from assignments where incident_id = ? and ended_at is null",
                incidentId);
    }

    private int changesOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from status_changes where incident_id = ?", Integer.class,
                incidentId);
    }

    private int noticesOf(long recipientId, long incidentId) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ? and incident_id = ?",
                Integer.class, recipientId, incidentId);
    }

    // IncidentStatusChanged a IN_PROGRESS y la auditoría INCIDENT_STARTED de la incidencia, que deben ir a la par
    private long startedEventsOf(long incidentId) {
        long statusChanged = events.stream(IncidentStatusChanged.class)
                .filter(event -> event.incidentId() == incidentId && event.toStatus() == IncidentStatus.IN_PROGRESS)
                .count();
        long audited = events.stream(AuditableAction.class)
                .filter(audit -> audit.resourceId() == incidentId && "INCIDENT_STARTED".equals(audit.action()))
                .count();
        assertThat(audited).isEqualTo(statusChanged);
        return statusChanged;
    }
}
