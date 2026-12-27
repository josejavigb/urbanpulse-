package com.urbanpulse.backend.lifecycle;

import static com.urbanpulse.backend.incidents.IncidentStatus.ASSIGNED;
import static com.urbanpulse.backend.incidents.IncidentStatus.CLOSED;
import static com.urbanpulse.backend.incidents.IncidentStatus.IN_PROGRESS;
import static com.urbanpulse.backend.incidents.IncidentStatus.REJECTED;
import static com.urbanpulse.backend.incidents.IncidentStatus.REOPENED;
import static com.urbanpulse.backend.incidents.IncidentStatus.REPORTED;
import static com.urbanpulse.backend.incidents.IncidentStatus.RESOLVED;
import static com.urbanpulse.backend.incidents.IncidentStatus.VALIDATED;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.ASSIGN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.CLOSE;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.CONFIRM;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REJECT;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REOPEN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.REQUEST_INFO;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.RESOLVE;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.RETURN;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.SET_PRIORITY;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.START;
import static com.urbanpulse.backend.lifecycle.LifecycleAction.VALIDATE;
import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Las dos tablas de "Qué puede hacer cada rol" (spec lifecycle/023, criterios 12 y 13), una fila por caso. Lo esperado
 * va escrito como en la spec; cada acción, ofrecida o no, se ejecuta de verdad sobre una incidencia recién creada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AvailableActionsIntegrationTest {

    /** Quién mira: el ciudadano que la reportó, otro ciudadano o el personal. */
    private enum Viewer { OWNER, STRANGER, OPERATOR, ADMIN, AUDITOR, TECHNICIAN }

    /** La asignación activa; salvo en la de otro departamento, es del departamento del técnico que mira. */
    private enum Work {
        NONE, DEPARTMENT, DEPARTMENT_RESOLVED_BEFORE, ME, MY_TEAM, OTHER_TECHNICIAN, OTHER_TEAM, STARTED_BY_ME, STARTED_BY_OTHER,
        FOREIGN_DESIGNATING_ME, FOREIGN_STARTED_BY_ME
    }

    /** Una fila de la tabla; actions nulo quiere decir que no puede verla (404). */
    private record Row(Viewer viewer, IncidentStatus status, Work work, List<LifecycleAction> actions,
                       boolean canContribute) {

        @Override
        public String toString() {
            String expected = actions == null ? "404" : actions + (canContribute ? " aporta" : " no aporta");
            return viewer + " · " + status + " · " + work + " -> " + expected;
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    // Cada incidencia va en un sitio distinto, lejos de las de otros tests: cientos en el mismo punto saldrían como
    // duplicadas entre sí y atascarían los avisos de los tests siguientes
    private static final AtomicInteger PLACES = new AtomicInteger();

    private final List<Long> users = new ArrayList<>();
    private final List<Long> teams = new ArrayList<>();
    private final List<Long> departments = new ArrayList<>();

    private long department;
    private long foreignDepartment;
    private long citizen;
    private long stranger;
    private long operator;
    private long admin;
    private long auditor;
    private long technician;
    private long otherTechnician;
    private long myTeam;
    private long otherTeam;

    @BeforeEach
    void createPeople() {
        department = department();
        foreignDepartment = department();
        citizen = user(Role.CITIZEN);
        stranger = user(Role.CITIZEN);
        operator = user(Role.OPERATOR);
        admin = user(Role.ADMIN);
        auditor = user(Role.AUDITOR);
        technician = technicianOf(department);
        otherTechnician = technicianOf(department);
        myTeam = team(technician);
        otherTeam = team(otherTechnician);
    }

    @AfterEach
    void cleanUp() {
        teams.forEach(id -> jdbc.update("delete from team_members where team_id = ?", id));
        teams.forEach(id -> jdbc.update("delete from teams where id = ?", id));
        users.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        departments.forEach(id -> jdbc.update("delete from departments where id = ?", id));
        users.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    static Stream<Row> citizenOperatorAndAdmin() {
        return Stream.of(
                owner(REPORTED, Work.NONE, List.of(), true),
                operator(REPORTED, Work.NONE, List.of(VALIDATE, REJECT, REQUEST_INFO, SET_PRIORITY), true),
                admin(REPORTED, Work.NONE),
                owner(VALIDATED, Work.NONE, List.of(), true),
                operator(VALIDATED, Work.NONE, List.of(REJECT, ASSIGN, SET_PRIORITY), true),
                admin(VALIDATED, Work.NONE),
                owner(ASSIGNED, Work.DEPARTMENT, List.of(), true),
                operator(ASSIGNED, Work.DEPARTMENT, List.of(REJECT, ASSIGN, SET_PRIORITY), true),
                admin(ASSIGNED, Work.DEPARTMENT),
                owner(ASSIGNED, Work.DEPARTMENT_RESOLVED_BEFORE, List.of(), true),
                operator(ASSIGNED, Work.DEPARTMENT_RESOLVED_BEFORE, List.of(ASSIGN, SET_PRIORITY), true),
                admin(ASSIGNED, Work.DEPARTMENT_RESOLVED_BEFORE),
                owner(IN_PROGRESS, Work.STARTED_BY_OTHER, List.of(), true),
                operator(IN_PROGRESS, Work.STARTED_BY_OTHER, List.of(ASSIGN, SET_PRIORITY), true),
                admin(IN_PROGRESS, Work.STARTED_BY_OTHER),
                owner(RESOLVED, Work.STARTED_BY_OTHER, List.of(REOPEN, CONFIRM), true),
                operator(RESOLVED, Work.STARTED_BY_OTHER, List.of(CLOSE, REOPEN, SET_PRIORITY), true),
                admin(RESOLVED, Work.STARTED_BY_OTHER),
                owner(REOPENED, Work.STARTED_BY_OTHER, List.of(), true),
                operator(REOPENED, Work.STARTED_BY_OTHER, List.of(ASSIGN, SET_PRIORITY), true),
                admin(REOPENED, Work.STARTED_BY_OTHER),
                owner(REJECTED, Work.NONE, List.of(), false),
                operator(REJECTED, Work.NONE, List.of(), false),
                admin(REJECTED, Work.NONE),
                owner(CLOSED, Work.STARTED_BY_OTHER, List.of(), false),
                operator(CLOSED, Work.STARTED_BY_OTHER, List.of(), false),
                admin(CLOSED, Work.STARTED_BY_OTHER));
    }

    static Stream<Row> technicians() {
        return Stream.of(
                hidden(Viewer.TECHNICIAN, REPORTED, Work.NONE),
                hidden(Viewer.TECHNICIAN, VALIDATED, Work.NONE),
                hidden(Viewer.TECHNICIAN, REJECTED, Work.NONE),
                technician(ASSIGNED, Work.DEPARTMENT, List.of(START), false),
                technician(ASSIGNED, Work.ME, List.of(START), true),
                technician(ASSIGNED, Work.MY_TEAM, List.of(START), true),
                technician(ASSIGNED, Work.OTHER_TECHNICIAN, List.of(), false),
                technician(ASSIGNED, Work.OTHER_TEAM, List.of(), false),
                technician(IN_PROGRESS, Work.STARTED_BY_ME, List.of(RESOLVE, RETURN), true),
                technician(IN_PROGRESS, Work.STARTED_BY_OTHER, List.of(), false),
                technician(RESOLVED, Work.STARTED_BY_ME, List.of(), true),
                technician(RESOLVED, Work.STARTED_BY_OTHER, List.of(), false),
                technician(REOPENED, Work.STARTED_BY_ME, List.of(), true),
                technician(REOPENED, Work.STARTED_BY_OTHER, List.of(), false),
                // Rechazada ya asignada (spec 027, criterio 4): la ven, sin acciones y sin aportar
                technician(REJECTED, Work.DEPARTMENT, List.of(), false),
                technician(REJECTED, Work.ME, List.of(), false),
                technician(REJECTED, Work.OTHER_TECHNICIAN, List.of(), false),
                hidden(Viewer.TECHNICIAN, REJECTED, Work.FOREIGN_DESIGNATING_ME),
                technician(CLOSED, Work.STARTED_BY_ME, List.of(), false),
                technician(CLOSED, Work.STARTED_BY_OTHER, List.of(), false),
                hidden(Viewer.TECHNICIAN, ASSIGNED, Work.FOREIGN_DESIGNATING_ME),
                hidden(Viewer.TECHNICIAN, IN_PROGRESS, Work.FOREIGN_STARTED_BY_ME),
                hidden(Viewer.TECHNICIAN, RESOLVED, Work.FOREIGN_STARTED_BY_ME),
                hidden(Viewer.TECHNICIAN, REOPENED, Work.FOREIGN_STARTED_BY_ME),
                hidden(Viewer.TECHNICIAN, CLOSED, Work.FOREIGN_STARTED_BY_ME));
    }

    static Stream<Row> outsiders() {
        return Stream.of(
                hidden(Viewer.STRANGER, REPORTED, Work.NONE),
                hidden(Viewer.STRANGER, RESOLVED, Work.STARTED_BY_OTHER),
                hidden(Viewer.AUDITOR, REPORTED, Work.NONE),
                hidden(Viewer.AUDITOR, RESOLVED, Work.STARTED_BY_OTHER));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource({"citizenOperatorAndAdmin", "technicians", "outsiders"})
    void availableActions_forEveryRowOfTheSpec_matchWhatTheServerReallyAllows(Row row) throws Exception {
        assertOfferedActions(row);
        for (LifecycleAction action : LifecycleAction.values()) {
            assertActionBehavesAsOffered(row, action);
        }
        assertCommentBehavesAsCanContribute(row);
    }

    private void assertOfferedActions(Row row) throws Exception {
        long incidentId = incidentIn(row);

        MvcResult result = perform(row.viewer(), get("/api/v1/incidents/{id}/available-actions", incidentId));

        if (row.actions() == null) {
            assertThat(status(result)).isEqualTo(404);
            return;
        }
        assertThat(status(result)).isEqualTo(200);
        String body = result.getResponse().getContentAsString();
        List<String> actions = JsonPath.read(body, "$.actions");
        assertThat(actions).containsExactlyElementsOf(row.actions().stream().map(Enum::name).toList());
        assertThat(JsonPath.<Boolean>read(body, "$.canContribute")).isEqualTo(row.canContribute());
    }

    private void assertActionBehavesAsOffered(Row row, LifecycleAction action) throws Exception {
        long incidentId = incidentIn(row);
        List<Object> before = stateOf(incidentId);

        int status = status(perform(row.viewer(), request(action, incidentId)));

        if (row.actions() != null && row.actions().contains(action)) {
            assertThat(status).as("%s", action).isEqualTo(200);
            return;
        }
        // El técnico fuera de su ámbito no averigua nada al empezar, resolver ni devolver (criterio 15 y spec 027)
        if (row.actions() == null && row.viewer() == Viewer.TECHNICIAN && List.of(START, RESOLVE, RETURN).contains(action)) {
            assertThat(status).as("%s", action).isEqualTo(404);
        }
        assertThat(status).as("%s", action).isIn(403, 404, 409);
        assertThat(stateOf(incidentId)).as("%s no cambia nada", action).isEqualTo(before);
    }

    private void assertCommentBehavesAsCanContribute(Row row) throws Exception {
        long incidentId = incidentIn(row);

        int status = status(perform(row.viewer(), post("/api/v1/incidents/{id}/comments", incidentId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Sigue igual\"}")));

        if (row.actions() == null) {
            assertThat(status).isEqualTo(404);
        } else if (row.canContribute()) {
            assertThat(status).isEqualTo(201);
        } else {
            assertThat(status).isIn(403, 404, 409);
        }
    }

    private MockHttpServletRequestBuilder request(LifecycleAction action, long incidentId) {
        String path = "/api/v1/incidents/{id}:";
        return switch (action) {
            case VALIDATE -> withReason(path + "validate", incidentId);
            case REJECT -> withReason(path + "reject", incidentId);
            case REQUEST_INFO -> withReason(path + "request-info", incidentId);
            case ASSIGN -> post(path + "assign", incidentId).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"departmentId\":" + department + ",\"reason\":\"Es de alumbrado\"}");
            case START -> post(path + "start", incidentId);
            case RESOLVE -> withReason(path + "resolve", incidentId);
            case RETURN -> withReason(path + "return", incidentId);
            case CLOSE -> withReason(path + "close", incidentId);
            case REOPEN -> withReason(path + "reopen", incidentId);
            case CONFIRM -> post(path + "confirm", incidentId);
            case SET_PRIORITY -> post(path + "set-priority", incidentId).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"priority\":\"HIGH\",\"reason\":\"Zona escolar\"}");
        };
    }

    private static MockHttpServletRequestBuilder withReason(String path, long incidentId) {
        return post(path, incidentId).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Motivo\"}");
    }

    private MvcResult perform(Viewer viewer, MockHttpServletRequestBuilder request) throws Exception {
        switch (viewer) {
            case OWNER -> as(citizen, Role.CITIZEN);
            case STRANGER -> as(stranger, Role.CITIZEN);
            case OPERATOR -> as(operator, Role.OPERATOR);
            case ADMIN -> as(admin, Role.ADMIN);
            case AUDITOR -> as(auditor, Role.AUDITOR);
            case TECHNICIAN -> as(technician, Role.TECHNICIAN);
        }
        return mvc.perform(request).andReturn();
    }

    private void as(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private long incidentIn(Row row) {
        as(citizen, Role.CITIZEN);
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, -40 + PLACES.getAndIncrement() * 0.01, 10, LocationSource.MAP, null))
                .id();
        jdbc.update("update incidents set status = ? where id = ?", row.status().name(), incidentId);
        switch (row.work()) {
            case NONE -> { }
            case DEPARTMENT -> assign(incidentId, department, null, null, null);
            case DEPARTMENT_RESOLVED_BEFORE -> {
                resolvedBefore(incidentId);
                assign(incidentId, department, null, null, null);
            }
            case ME -> assign(incidentId, department, null, technician, null);
            case MY_TEAM -> assign(incidentId, department, null, null, myTeam);
            case OTHER_TECHNICIAN -> assign(incidentId, department, null, otherTechnician, null);
            case OTHER_TEAM -> assign(incidentId, department, null, null, otherTeam);
            case STARTED_BY_ME -> assign(incidentId, department, technician, null, null);
            case STARTED_BY_OTHER -> assign(incidentId, department, otherTechnician, null, null);
            case FOREIGN_DESIGNATING_ME -> assign(incidentId, foreignDepartment, null, technician, null);
            case FOREIGN_STARTED_BY_ME -> assign(incidentId, foreignDepartment, technician, null, null);
        }
        return incidentId;
    }

    private void resolvedBefore(long incidentId) {
        jdbc.update("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, ?, 'IN_PROGRESS', 'RESOLVED', 'Farola cambiada', now() - interval '2 hours')""",
                incidentId, otherTechnician);
    }

    private void assign(long incidentId, long departmentId, Long startedBy, Long designatedTechnician,
                        Long designatedTeam) {
        jdbc.update("""
                insert into assignments (incident_id, department_id, technician_id, assigned_by, started_at,
                        designated_technician_id, designated_team_id)
                values (?, ?, ?, ?, now() - interval '1 hour', ?, ?)""",
                incidentId, departmentId, startedBy, operator, designatedTechnician, designatedTeam);
    }

    // Todo lo que una acción puede cambiar
    private List<Object> stateOf(long incidentId) {
        return List.of(
                jdbc.queryForList("select status, priority from incidents where id = ?", incidentId),
                jdbc.queryForList("select * from status_changes where incident_id = ? order by id", incidentId),
                jdbc.queryForList("select * from priority_changes where incident_id = ? order by id", incidentId),
                jdbc.queryForList("select * from assignments where incident_id = ? order by id", incidentId));
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 023 acciones " + System.nanoTime());
        departments.add(id);
        return id;
    }

    private long user(Role role) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Persona de prueba', ?, now()) returning id""", Long.class,
                "acciones-" + System.nanoTime() + "@test.urbanpulse.dev", "x".repeat(60), role.name());
        users.add(id);
        return id;
    }

    private long technicianOf(long departmentId) {
        long id = user(Role.TECHNICIAN);
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        return id;
    }

    private long team(long member) {
        long id = jdbc.queryForObject(
                "insert into teams (department_id, name, active) values (?, ?, true) returning id", Long.class,
                department, "Cuadrilla " + System.nanoTime());
        jdbc.update("insert into team_members (team_id, user_id) values (?, ?)", id, member);
        teams.add(id);
        return id;
    }

    private static Row owner(IncidentStatus status, Work work, List<LifecycleAction> actions, boolean canContribute) {
        return new Row(Viewer.OWNER, status, work, actions, canContribute);
    }

    private static Row operator(IncidentStatus status, Work work, List<LifecycleAction> actions,
                                boolean canContribute) {
        return new Row(Viewer.OPERATOR, status, work, actions, canContribute);
    }

    // El administrador no tiene ninguna acción ni aporta, en ningún estado
    private static Row admin(IncidentStatus status, Work work) {
        return new Row(Viewer.ADMIN, status, work, List.of(), false);
    }

    private static Row technician(IncidentStatus status, Work work, List<LifecycleAction> actions,
                                  boolean canContribute) {
        return new Row(Viewer.TECHNICIAN, status, work, actions, canContribute);
    }

    private static Row hidden(Viewer viewer, IncidentStatus status, Work work) {
        return new Row(viewer, status, work, null, false);
    }
}
