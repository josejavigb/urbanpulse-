package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.lifecycle.domain.Assignment;
import com.urbanpulse.backend.lifecycle.domain.AssignmentRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Asignación de punta a punta contra PostgreSQL real (spec lifecycle/002): HTTP, servicio, base de datos, eventos y
 * auditoría. Los departamentos son los reales de la migración de identity. El usuario se simula con asUser, cuyo
 * requireAnyRole se comporta como el real, como en StatusChangeIntegrationTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
class AssignmentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(12_000);
    private static final String REASON = "Es de alumbrado";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private CurrentUserService currentUserService;

    // Solo empieza un técnico de los departamentos de la asignación (spec 010)
    @MockitoBean
    private UserDirectory userDirectory;

    @MockitoSpyBean
    private AssignmentRepository assignmentRepository;

    // Departamentos de cada técnico simulado. Los tests solo apuntan aquí: NotificationListener consulta
    // userDirectory en otro hilo después de cada :assign, y simular un mock mientras otro hilo lo usa no es seguro
    private final Map<Long, Set<Long>> technicianDepartments = new ConcurrentHashMap<>();

    private long department;
    private long otherDepartment;

    @BeforeEach
    void setUp() {
        List<Long> active = jdbc.queryForList("select id from departments where active order by id limit 2", Long.class);
        department = active.get(0);
        otherDepartment = active.get(1);
        technicianDepartments.clear();
        when(userDirectory.departmentIdsOf(any())).thenAnswer(invocation -> {
            Long userId = invocation.getArgument(0);
            return userId == null ? Set.of() : technicianDepartments.getOrDefault(userId, Set.of());
        });
    }

    @Test
    void assign_fromValidated_movesToAssignedWithActiveAssignmentAndStatusChange() throws Exception {
        // given (criterio 1)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        long operator = asUser(Role.OPERATOR);

        // when
        MvcResult result = assign(incidentId, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.status")).isEqualTo("ASSIGNED");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        assertThat(assignmentsOf(incidentId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("department_id", department);
            assertThat(row).containsEntry("assigned_by", operator);
            assertThat(row.get("technician_id")).isNull();
            assertThat(row.get("ended_at")).isNull();
        });
        assertThat(changesOf(incidentId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("from_status", "VALIDATED");
            assertThat(row).containsEntry("to_status", "ASSIGNED");
            assertThat(row).containsEntry("actor_id", operator);
            assertThat(row).containsEntry("reason", REASON);
        });
    }

    @Test
    void assign_fromReopened_closesThePreviousAndCreatesAnActiveOneWithoutTechnician() throws Exception {
        // given (criterio 2): la asignación anterior la aceptó un técnico
        long incidentId = incidentIn(IncidentStatus.REOPENED);
        long previous = activeAssignment(incidentId, otherDepartment, 99L);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = assign(incidentId, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        List<Map<String, Object>> rows = assignmentsOf(incidentId);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("id", previous);
        assertThat(rows.get(0).get("ended_at")).isNotNull();
        assertThat(rows.get(1).get("ended_at")).isNull();
        assertThat(rows.get(1).get("technician_id")).isNull();
        assertThat(rows.get(1)).containsEntry("department_id", department);
    }

    @Test
    void assign_inAssigned_reassignsStayingAssignedWithoutEvent() throws Exception {
        // given (criterios 3, 4 y 13)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);

        // when
        MvcResult result = assign(incidentId, otherDepartment, "Es de parques");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);
        List<Map<String, Object>> rows = assignmentsOf(incidentId);
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(row -> row.get("ended_at") == null).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("department_id", otherDepartment));
        assertThat(changesOf(incidentId)).extracting(row -> row.get("from_status") + "->" + row.get("to_status"))
                .containsExactly("VALIDATED->ASSIGNED", "ASSIGNED->ASSIGNED");
        assertThat(changesOf(incidentId).get(1)).containsEntry("reason", "Es de parques");
        // solo la primera asignación cambió el estado
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .singleElement()
                .satisfies(event -> assertThat(event.fromStatus()).isEqualTo(IncidentStatus.VALIDATED));
    }

    @Test
    void assign_toInactiveOrMissingDepartment_returns422AndChangesNothing() throws Exception {
        // given (criterio 5)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        Long inactive = jdbc.queryForObject(
                "insert into departments (name, active) values (?, false) returning id", Long.class,
                "Departamento de baja " + incidentId);
        try {
            // when
            MvcResult toInactive = assign(incidentId, inactive, REASON);
            MvcResult toMissing = assign(incidentId, 999_999L, REASON);

            // then
            assertThat(toInactive.getResponse().getStatus()).isEqualTo(422);
            assertThat(codeOf(toInactive)).isEqualTo("INVALID_DEPARTMENT");
            assertThat(toMissing.getResponse().getStatus()).isEqualTo(422);
            assertThat(codeOf(toMissing)).isEqualTo("INVALID_DEPARTMENT");
        } finally {
            jdbc.update("delete from departments where id = ?", inactive);
        }
        assertNothingChanged(incidentId, IncidentStatus.VALIDATED);
    }

    @Test
    void assign_withInvalidBody_returns422AndChangesNothing() throws Exception {
        // given (criterio 6)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);

        // when
        int withoutDepartment = assignJson(incidentId, "{\"reason\":\"" + REASON + "\"}").getResponse().getStatus();
        int blankReason = assignJson(incidentId, "{\"departmentId\":" + department + ",\"reason\":\" \"}")
                .getResponse().getStatus();
        int tooLong = assign(incidentId, department, "a".repeat(2001)).getResponse().getStatus();

        // then
        assertThat(List.of(withoutDepartment, blankReason, tooLong)).containsOnly(422);
        assertNothingChanged(incidentId, IncidentStatus.VALIDATED);
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REPORTED", "RESOLVED", "REJECTED", "CLOSED"})
    void assign_inNotAssignableStatus_returns409AndChangesNothing(IncidentStatus status) throws Exception {
        // given (criterio 7)
        long incidentId = incidentIn(status);
        asUser(Role.OPERATOR);

        // when
        MvcResult result = assign(incidentId, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(codeOf(result)).isEqualTo("INVALID_STATUS_TRANSITION");
        assertNothingChanged(incidentId, status);
    }

    @Test
    void assign_onMissingIncident_returns404() throws Exception {
        // given (criterio 8)
        asUser(Role.OPERATOR);

        // when
        MvcResult result = assign(99_999_999L, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "TECHNICIAN", "ADMIN"})
    void assign_withoutOperatorRole_returns403AndChangesNothing(Role role) throws Exception {
        // given (criterio 9)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(role);

        // when
        MvcResult result = assign(incidentId, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(result)).isEqualTo("FORBIDDEN");
        assertNothingChanged(incidentId, IncidentStatus.VALIDATED);
    }

    @Test
    void start_thenResolve_onlyTheTechnicianWhoAcceptedCanResolve() throws Exception {
        // given (criterios 10 y 11)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        long technician = asUser(Role.TECHNICIAN);
        technicianOf(technician, department);

        // when
        int started = action(incidentId, "start", null).getResponse().getStatus();
        Object acceptedBy = assignmentsOf(incidentId).get(0).get("technician_id");
        technicianOf(asUser(Role.TECHNICIAN), department);
        MvcResult byAnother = action(incidentId, "resolve", "Farola cambiada");
        IncidentStatus afterAnother = statusOf(incidentId);
        asUser(technician, Role.TECHNICIAN);
        int byTheOne = action(incidentId, "resolve", "Farola cambiada").getResponse().getStatus();

        // then
        assertThat(started).isEqualTo(200);
        assertThat(acceptedBy).isEqualTo(technician);
        assertThat(byAnother.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(byAnother)).isEqualTo("FORBIDDEN");
        assertThat(afterAnother).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(byTheOne).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.RESOLVED);
    }

    @Test
    void statusHistory_afterAssignAndReassign_showsOneChangePerAssignmentAndKeepsEveryAssignment() throws Exception {
        // given (criterio 12)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        long operator = asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        assign(incidentId, otherDepartment, "Es de parques");

        // when
        String body = mvc.perform(get("/api/v1/incidents/" + incidentId + "/status-changes"))
                .andReturn().getResponse().getContentAsString();

        // then
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].reason")).containsExactly("Es de parques", REASON);
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].actor.type")).containsOnly("SELF");
        assertThat(jdbc.queryForList("select actor_id from status_changes where incident_id = ?", Long.class,
                incidentId)).containsOnly(operator);
        assertThat(assignmentsOf(incidentId)).hasSize(2);
    }

    @Test
    void assign_whenRecordingTheStatusChangeFails_keepsStatusAndPreviousAssignment() throws Exception {
        // given (criterio 14): una CHECK que rechaza cualquier fila nueva de status_changes
        long incidentId = incidentIn(IncidentStatus.REOPENED);
        long previous = activeAssignment(incidentId, otherDepartment, 99L);
        asUser(Role.OPERATOR);
        jdbc.execute("ALTER TABLE status_changes ADD CONSTRAINT status_changes_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            MvcResult result = assign(incidentId, department, REASON);

            // then
            assertThat(result.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("ALTER TABLE status_changes DROP CONSTRAINT status_changes_test_block_check");
        }
        assertPreviousStillActive(incidentId, previous, IncidentStatus.REOPENED);
    }

    @Test
    void assign_whenRecordingTheAssignmentFails_keepsStatusAndAnswers500NotConflict() throws Exception {
        // given (criterio 14): otra restricción de assignments no es un ASSIGNMENT_CONFLICT
        long incidentId = incidentIn(IncidentStatus.REOPENED);
        long previous = activeAssignment(incidentId, otherDepartment, 99L);
        asUser(Role.OPERATOR);
        jdbc.execute("ALTER TABLE assignments ADD CONSTRAINT assignments_test_block_check CHECK (false) NOT VALID");
        try {
            // when
            MvcResult result = assign(incidentId, department, REASON);

            // then
            assertThat(result.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("ALTER TABLE assignments DROP CONSTRAINT assignments_test_block_check");
        }
        assertPreviousStillActive(incidentId, previous, IncidentStatus.REOPENED);
    }

    @Test
    void assign_whenAnotherActiveAssignmentSlipsIn_returns409AssignmentConflict() throws Exception {
        // given: justo antes de insertar, otra transacción confirma una asignación activa de la misma incidencia
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        TransactionTemplate separate = new TransactionTemplate(transactionManager);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // el espía de un repositorio (un proxy de interfaz) no admite callRealMethod: se delega en su respuesta por
        // defecto, que llama al repositorio real
        Answer<?> real = Mockito.mockingDetails(assignmentRepository).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Assignment assignment = invocation.getArgument(0);
            if (assignment.getIncidentId() == incidentId) {
                separate.executeWithoutResult(status -> activeAssignment(incidentId, otherDepartment, null));
            }
            return real.answer(invocation);
        }).when(assignmentRepository).saveAndFlush(any(Assignment.class));

        // when
        MvcResult result = assign(incidentId, department, REASON);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(codeOf(result)).isEqualTo("ASSIGNMENT_CONFLICT");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(changesOf(incidentId)).isEmpty();
        assertThat(assignmentsOf(incidentId)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("department_id", otherDepartment));
    }

    @Test
    void assignmentHistory_asStaff_returnsNewestFirstPaginated() throws Exception {
        // given (criterio 15)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        assign(incidentId, otherDepartment, "Es de parques");
        long technician = NEXT_USER.incrementAndGet();
        technicianOf(technician, otherDepartment);   // la asignación vigente es de otherDepartment (spec incidents/011)

        for (Role role : List.of(Role.OPERATOR, Role.ADMIN)) {
            asUser(role);

            // when
            String first = history(incidentId, 1, null).getResponse().getContentAsString();
            String token = JsonPath.read(first, "$.nextPageToken");
            String second = history(incidentId, 1, token).getResponse().getContentAsString();

            // then
            assertThat(JsonPath.<List<Integer>>read(first, "$.items[*].departmentId"))
                    .containsExactly((int) otherDepartment);
            assertThat(JsonPath.<Object>read(first, "$.items[0].endedAt")).isNull();
            assertThat(JsonPath.<List<Integer>>read(second, "$.items[*].departmentId"))
                    .containsExactly((int) department);
            assertThat(JsonPath.<Object>read(second, "$.items[0].endedAt")).isNotNull();
            assertThat(JsonPath.<Object>read(second, "$.nextPageToken")).isNull();
        }

        // spec lifecycle/023: el técnico recibe solo la activa, sin paginar
        asUser(technician, Role.TECHNICIAN);
        String own = history(incidentId, 1, null).getResponse().getContentAsString();
        assertThat(JsonPath.<List<Integer>>read(own, "$.items[*].departmentId"))
                .containsExactly((int) otherDepartment);
        assertThat(JsonPath.<Object>read(own, "$.items[0].endedAt")).isNull();
        assertThat(JsonPath.<Object>read(own, "$.nextPageToken")).isNull();
    }

    @Test
    void paginacion_assignmentHistory_withTiedStartedAt_walksEveryPageWithoutRepeatsOrGaps() throws Exception {
        // given: spec shared/003, criterio 2. Tres asignaciones con el mismo startedAt (fijado por SQL)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        assign(incidentId, otherDepartment, "Es de parques");
        assign(incidentId, department, REASON);
        jdbc.update("update assignments set started_at = timestamptz '2026-01-01 10:00:00+00' where incident_id = ?",
                incidentId);
        List<Long> expected = jdbc.queryForList(
                "select id from assignments where incident_id = ? order by id desc", Long.class, incidentId);
        assertThat(expected).hasSize(3);

        // when: se recorren todas las páginas de una en una
        List<Long> walked = new ArrayList<>();
        String token = null;
        String page;
        do {
            page = history(incidentId, 1, token).getResponse().getContentAsString();
            JsonPath.<List<Number>>read(page, "$.items[*].id").forEach(id -> walked.add(id.longValue()));
            token = JsonPath.read(page, "$.nextPageToken");
        } while (token != null && walked.size() <= expected.size());

        // then: el empate se desempata por id descendente, sin repetir ni perder ninguna, y la última página es nula
        assertThat(walked).containsExactlyElementsOf(expected);
        assertThat(JsonPath.<Object>read(page, "$.nextPageToken")).isNull();
    }

    @Test
    void assignmentHistory_asOwnerCitizen_returns403() throws Exception {
        // given (criterio 16): aunque sea el dueño
        long citizen = NEXT_USER.incrementAndGet();
        long incidentId = reportedIncidentOf(citizen);
        asUser(citizen, Role.CITIZEN);

        // when
        MvcResult result = history(incidentId, null, null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(result)).isEqualTo("FORBIDDEN");
    }

    @Test
    void assignmentHistory_onMissingIncident_returns404() throws Exception {
        // given (criterio 17)
        asUser(Role.OPERATOR);

        // when
        MvcResult result = history(99_999_999L, null, null);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(codeOf(result)).isEqualTo("INCIDENT_NOT_FOUND");
    }

    @Test
    void assignAndStatusChanges_whenTheyChangeSomething_publishTheirAuditEntries() throws Exception {
        // given (RF18, decisión 14)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        assign(incidentId, otherDepartment, "Es de parques");
        long technician = asUser(Role.TECHNICIAN);
        technicianOf(technician, otherDepartment);
        action(incidentId, "start", null);
        asUser(Role.OPERATOR);
        // desde la spec 018, IN_PROGRESS se puede reasignar: el 409 se provoca desde CLOSED
        jdbc.update("update incidents set status = 'CLOSED' where id = ?", incidentId);
        assign(incidentId, department, REASON); // 409: no se audita

        // then
        assertThat(events.stream(AuditableAction.class).filter(audit -> audit.resourceId() == incidentId))
                .extracting(AuditableAction::action)
                .containsExactly("INCIDENT_CREATED", "INCIDENT_ASSIGNED", "INCIDENT_ASSIGNED", "INCIDENT_STARTED");
    }

    @Test
    void assignAndReassign_publishOneIncidentAssignedEach_andAFailedAssignPublishesNone() throws Exception {
        // given (spec 010, criterios 9, 10 y 11)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);

        // when
        int assigned = assign(incidentId, department, REASON).getResponse().getStatus();
        int reassigned = assign(incidentId, otherDepartment, "Es de parques").getResponse().getStatus();
        jdbc.update("update incidents set status = 'CLOSED' where id = ?", incidentId);
        int conflict = assign(incidentId, department, REASON).getResponse().getStatus();

        // then
        assertThat(List.of(assigned, reassigned, conflict)).containsExactly(200, 200, 409);
        List<Map<String, Object>> assignments = assignmentsOf(incidentId);
        assertThat(events.stream(IncidentAssigned.class).filter(event -> event.incidentId() == incidentId))
                .extracting(IncidentAssigned::departmentId)
                .containsExactly(department, otherDepartment);
        assertThat(assignments).hasSize(2);
    }

    @Test
    void incidentIdsAssignedTo_afterAssignAndReassign_returnsOnlyTheActiveDepartment() throws Exception {
        // given (decisión 12)
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(incidentId, department, REASON);
        assign(incidentId, otherDepartment, "Es de parques");

        // when / then
        assertThat(assignmentService.incidentIdsAssignedTo(otherDepartment)).contains(incidentId);
        assertThat(assignmentService.incidentIdsAssignedTo(department)).doesNotContain(incidentId);
    }

    @Test
    void assignedAmong_returnsTheSameAsIncidentIdsAssignedTo_limitedToTheBatch() throws Exception {
        // given (spec search/019): una de cada departamento, una reasignada, una cerrada, una sin asignar y otra fuera del lote
        List<Long> batch = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            batch.add(incidentIn(IncidentStatus.VALIDATED));
        }
        long outside = incidentIn(IncidentStatus.VALIDATED);
        asUser(Role.OPERATOR);
        assign(batch.get(0), department, REASON);
        assign(batch.get(1), otherDepartment, REASON);
        assign(batch.get(2), department, REASON);
        assign(batch.get(2), otherDepartment, "Es de parques");
        assign(batch.get(3), department, REASON);
        jdbc.update("update incidents set status = 'CLOSED' where id = ?", batch.get(3));
        assign(outside, department, REASON);

        // when / then
        assertThat(assignmentService.assignedAmong(batch, Set.of(department)))
                .containsExactlyInAnyOrder(batch.get(0), batch.get(3));
        assertThat(assignmentService.assignedAmong(batch, Set.of(department, otherDepartment)))
                .containsExactlyInAnyOrder(batch.get(0), batch.get(1), batch.get(2), batch.get(3));
        for (long id : List.of(department, otherDepartment)) {
            List<Long> expected = assignmentService.incidentIdsAssignedTo(id).stream().filter(batch::contains).toList();
            assertThat(assignmentService.assignedAmong(batch, Set.of(id))).containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    @Test
    void hasAssigned_onlyCountsActiveAssignments() {
        // given (spec search/019): un departamento con una asignación terminada y otro con una activa
        long ended = 990_001L;
        long active = 990_002L;
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        Assignment previous = Assignment.start(incidentId, ended, 1L, Instant.parse("2026-11-02T10:00:00Z"));
        previous.end(Instant.parse("2026-11-02T11:00:00Z"));
        assignmentRepository.saveAndFlush(previous);
        assignmentRepository.saveAndFlush(
                Assignment.start(incidentId, active, 1L, Instant.parse("2026-11-02T11:00:00Z")));

        // when / then
        assertThat(assignmentService.hasAssigned(Set.of(ended))).isFalse();
        assertThat(assignmentService.hasAssigned(Set.of(active))).isTrue();
        assertThat(assignmentService.hasAssigned(Set.of(ended, active))).isTrue();
    }

    private long asUser(Role role) {
        long userId = NEXT_USER.incrementAndGet();
        asUser(userId, role);
        return userId;
    }

    // El técnico pertenece al departamento (spec 010)
    private void technicianOf(long technicianId, long departmentId) {
        technicianDepartments.put(technicianId, Set.of(departmentId));
    }

    // Simula al usuario actual (LifecycleTestUsers.asUser)
    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private long reportedIncidentOf(long reporterId) {
        asUser(reporterId, Role.CITIZEN);
        return incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
    }

    private long incidentIn(IncidentStatus status) {
        long incidentId = reportedIncidentOf(NEXT_USER.incrementAndGet());
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        return incidentId;
    }

    private long activeAssignment(long incidentId, long departmentId, Long technicianId) {
        return jdbc.queryForObject("""
                insert into assignments (incident_id, department_id, technician_id, assigned_by, started_at)
                values (?, ?, ?, 1, now() - interval '1 hour') returning id""",
                Long.class, incidentId, departmentId, technicianId);
    }

    private MvcResult assign(long incidentId, long departmentId, String reason) throws Exception {
        return assignJson(incidentId, "{\"departmentId\":" + departmentId + ",\"reason\":\"" + reason + "\"}");
    }

    private MvcResult assignJson(long incidentId, String json) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":assign")
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private MvcResult action(long incidentId, String action, String reason) throws Exception {
        var request = post("/api/v1/incidents/" + incidentId + ":" + action);
        if (reason != null) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}");
        }
        return mvc.perform(request).andReturn();
    }

    private MvcResult history(long incidentId, Integer pageSize, String pageToken) throws Exception {
        var request = get("/api/v1/incidents/" + incidentId + "/assignments");
        if (pageSize != null) {
            request.param("pageSize", String.valueOf(pageSize));
        }
        if (pageToken != null) {
            request.param("pageToken", pageToken);
        }
        return mvc.perform(request).andReturn();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private void assertNothingChanged(long incidentId, IncidentStatus status) {
        assertThat(statusOf(incidentId)).isEqualTo(status);
        assertThat(assignmentsOf(incidentId)).isEmpty();
        assertThat(changesOf(incidentId)).isEmpty();
    }

    private void assertPreviousStillActive(long incidentId, long previous, IncidentStatus status) {
        assertThat(statusOf(incidentId)).isEqualTo(status);
        assertThat(assignmentsOf(incidentId)).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("id", previous);
            assertThat(row.get("ended_at")).isNull();
        });
        assertThat(changesOf(incidentId)).isEmpty();
        assertThat(events.stream(IncidentStatusChanged.class).filter(event -> event.incidentId() == incidentId))
                .isEmpty();
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private List<Map<String, Object>> assignmentsOf(long incidentId) {
        return jdbc.queryForList("""
                select id, department_id, technician_id, assigned_by, ended_at from assignments
                where incident_id = ? order by id""", incidentId);
    }

    private List<Map<String, Object>> changesOf(long incidentId) {
        return jdbc.queryForList(
                "select actor_id, from_status, to_status, reason from status_changes where incident_id = ? order by id",
                incidentId);
    }
}
