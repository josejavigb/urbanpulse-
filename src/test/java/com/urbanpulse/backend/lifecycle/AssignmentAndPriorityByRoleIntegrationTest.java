package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.shared.PageCursor;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Qué recibe cada rol en las asignaciones y en la prioridad (spec lifecycle/023): la respuesta entera se compara campo
 * a campo. Las filas se insertan por SQL para tener en una sola incidencia todos los casos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AssignmentAndPriorityByRoleIntegrationTest {

    private static final String ASSIGNMENTS = "assignments";
    private static final String PRIORITY_CHANGES = "priority-changes";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    private final List<Long> createdUsers = new ArrayList<>();

    private long department;
    private long team;
    private long citizen;
    private long operator;
    private long otherOperator;
    private long technician;
    private long otherTechnician;
    private long admin;
    private long incidentId;

    // De la más antigua a la más reciente
    private long toDepartment;
    private long toTechnician;
    private long toGoneTechnician;
    private long active;
    private long firstPriority;
    private long assistedPriority;
    private long lastPriority;

    @BeforeEach
    void createHistory() {
        department = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 023 asignaciones " + System.nanoTime());
        citizen = user("Carmen Ruiz", Role.CITIZEN);
        operator = user("Ana López", Role.OPERATOR);
        otherOperator = user("Luis Gómez", Role.OPERATOR);
        technician = user("Marta Díaz", Role.TECHNICIAN);
        otherTechnician = user("Pedro Sanz", Role.TECHNICIAN);
        admin = user("Elena Mora", Role.ADMIN);
        for (long id : List.of(technician, otherTechnician)) {
            jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, department);
        }
        team = jdbc.queryForObject("insert into teams (department_id, name) values (?, ?) returning id", Long.class,
                department, "Brigada de baja");
        jdbc.update("update teams set active = false where id = ?", team);

        when(currentUserService.currentUserId()).thenReturn(citizen);
        incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = 'IN_PROGRESS' where id = ?", incidentId);

        toDepartment = assignment(null, null, null, "2026-01-01T10:00:00Z", "2026-01-01T11:00:00Z");
        toTechnician = assignment(otherTechnician, null, otherTechnician, "2026-01-01T11:00:00Z",
                "2026-01-01T12:00:00Z");
        toGoneTechnician = assignment(Long.MAX_VALUE, null, null, "2026-01-01T12:00:00Z", "2026-01-01T13:00:00Z");
        active = assignment(null, team, technician, "2026-01-01T13:00:00Z", null);

        firstPriority = priorityChange(operator, null, "LOW", "Primera revisión", false, "2026-01-01T10:00:00Z");
        assistedPriority = priorityChange(otherOperator, "LOW", "HIGH", "La sugerida", true, "2026-01-01T11:00:00Z");
        lastPriority = priorityChange(operator, "HIGH", "URGENT", "Cruce sin luz", false, "2026-01-01T12:00:00Z");
    }

    // Las filas de priority_changes se quedan: la base de datos no deja borrarlas
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from assignments where incident_id = ?", incidentId);
        jdbc.update("delete from teams where id = ?", team);
        createdUsers.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        jdbc.update("delete from departments where id = ?", department);
        createdUsers.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @Test
    @Tag("regression")
    void histories_asTechnicianWithAForgedPageToken_returnTheSameSingleRow() throws Exception {
        // given: tokens bien formados que apuntan antes de las filas antiguas
        String olderAssignments = new PageCursor(Instant.parse("2026-01-01T13:00:00Z"), active).encode();
        String olderChanges = new PageCursor(Instant.parse("2026-01-01T12:00:00Z"), lastPriority).encode();

        // when / then: el token y el tamaño de página se ignoran, también si el token no se puede leer
        for (String query : List.of("?pageToken=" + olderAssignments, "?pageSize=1", "?pageToken=%25%25%25")) {
            assertOnly(active, read(technician, Role.TECHNICIAN, ASSIGNMENTS, query));
        }
        for (String query : List.of("?pageToken=" + olderChanges, "?pageSize=1", "?pageToken=%25%25%25")) {
            assertOnly(lastPriority, read(technician, Role.TECHNICIAN, PRIORITY_CHANGES, query));
        }
    }

    @Test
    @Tag("regression")
    void assignments_asTechnician_returnsOnlyTheActiveOneWithNamesAndNoIds() throws Exception {
        assertExactly(page(activeItem()), body(otherTechnician, Role.TECHNICIAN, ASSIGNMENTS));
    }

    @Test
    void assignments_asOperator_returnsAllWithNamesAndNoIds() throws Exception {
        assertExactly(allAssignments(), body(operator, Role.OPERATOR, ASSIGNMENTS));
    }

    @Test
    void assignments_asAdmin_returnsAllWithNamesAndNoIds() throws Exception {
        assertExactly(allAssignments(), body(admin, Role.ADMIN, ASSIGNMENTS));
    }

    @Test
    @Tag("regression")
    void priorityChanges_asTechnician_returnsOnlyTheLastOneWithoutName() throws Exception {
        assertExactly(page(change(lastPriority, actor("STAFF", null, null), "HIGH", "URGENT", "Cruce sin luz", false,
                "2026-01-01T12:00:00Z")), body(technician, Role.TECHNICIAN, PRIORITY_CHANGES));
    }

    @Test
    @Tag("regression")
    void priorityChanges_asTheOperatorWhoChangedIt_returnsAllWithSelf() throws Exception {
        String self = actor("SELF", null, null);
        assertExactly(allChanges(self, actor("STAFF", "Luis Gómez", "OPERATOR")),
                body(operator, Role.OPERATOR, PRIORITY_CHANGES));
    }

    @Test
    void priorityChanges_asAdmin_returnsAllWithNamesAndRoles() throws Exception {
        assertExactly(allChanges(actor("STAFF", "Ana López", "OPERATOR"), actor("STAFF", "Luis Gómez", "OPERATOR")),
                body(admin, Role.ADMIN, PRIORITY_CHANGES));
    }

    @Test
    void histories_asOwnerCitizen_return403() throws Exception {
        for (String history : List.of(ASSIGNMENTS, PRIORITY_CHANGES)) {
            MvcResult result = read(citizen, Role.CITIZEN, history, "");

            assertThat(result.getResponse().getStatus()).as(history).isEqualTo(403);
            assertThat(result.getResponse().getContentAsString()).contains("FORBIDDEN");
        }
    }

    private String allAssignments() {
        return page(
                activeItem(),
                assignmentItem(toGoneTechnician, null, null, null, "2026-01-01T12:00:00Z", "2026-01-01T13:00:00Z"),
                assignmentItem(toTechnician, "Pedro Sanz", null, "Pedro Sanz", "2026-01-01T11:00:00Z",
                        "2026-01-01T12:00:00Z"),
                assignmentItem(toDepartment, null, null, null, "2026-01-01T10:00:00Z", "2026-01-01T11:00:00Z"));
    }

    private String activeItem() {
        return assignmentItem(active, null, "Brigada de baja", "Marta Díaz", "2026-01-01T13:00:00Z", null);
    }

    private String allChanges(String ana, String luis) {
        return page(
                change(lastPriority, ana, "HIGH", "URGENT", "Cruce sin luz", false, "2026-01-01T12:00:00Z"),
                change(assistedPriority, luis, "LOW", "HIGH", "La sugerida", true, "2026-01-01T11:00:00Z"),
                change(firstPriority, ana, null, "LOW", "Primera revisión", false, "2026-01-01T10:00:00Z"));
    }

    private String assignmentItem(long id, String designated, String teamName, String acceptedBy, String startedAt,
                                  String endedAt) {
        return """
                {"id":%d,"incidentId":%d,"departmentId":%d,"designatedTechnicianName":%s,"designatedTeamName":%s,
                "acceptedByName":%s,"startedAt":"%s","endedAt":%s}"""
                .formatted(id, incidentId, department, quoted(designated), quoted(teamName), quoted(acceptedBy),
                        startedAt, quoted(endedAt));
    }

    private String change(long id, String actor, String from, String to, String reason, boolean assisted,
                          String createdAt) {
        return """
                {"id":%d,"incidentId":%d,"actor":%s,"oldPriority":%s,"newPriority":"%s","reason":"%s",
                "assisted":%s,"createdAt":"%s"}"""
                .formatted(id, incidentId, actor, quoted(from), to, reason, assisted, createdAt);
    }

    private static String actor(String type, String name, String role) {
        return "{\"type\":\"%s\",\"name\":%s,\"role\":%s}".formatted(type, quoted(name), quoted(role));
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String page(String... items) {
        return "{\"items\":[" + String.join(",", items) + "],\"nextPageToken\":null}";
    }

    // STRICT: un campo de más (un id de persona o de equipo, por ejemplo) hace fallar el test
    private static void assertExactly(String expected, String body) throws JSONException {
        JSONAssert.assertEquals(expected, body, JSONCompareMode.STRICT);
    }

    private static void assertOnly(long id, MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String body = result.getResponse().getContentAsString();
        assertThat(JsonPath.<List<Number>>read(body, "$.items[*].id")).extracting(Number::longValue)
                .containsExactly(id);
        assertThat(JsonPath.<Object>read(body, "$.nextPageToken")).isNull();
    }

    private String body(long userId, Role role, String history) throws Exception {
        MvcResult result = read(userId, role, history, "");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult read(long userId, Role role, String history, String query) throws Exception {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
        return mvc.perform(get("/api/v1/incidents/" + incidentId + "/" + history + query)).andReturn();
    }

    private long assignment(Long designatedTechnician, Long designatedTeam, Long acceptedBy, String startedAt,
                            String endedAt) {
        return jdbc.queryForObject("""
                insert into assignments (incident_id, department_id, assigned_by, designated_technician_id,
                        designated_team_id, technician_id, started_at, ended_at)
                values (?, ?, ?, ?, ?, ?, ?::timestamptz, ?::timestamptz) returning id""", Long.class,
                incidentId, department, operator, designatedTechnician, designatedTeam, acceptedBy, startedAt,
                endedAt);
    }

    private long priorityChange(long actorId, String from, String to, String reason, boolean assisted,
                                String createdAt) {
        return jdbc.queryForObject("""
                insert into priority_changes (incident_id, actor_id, old_priority, new_priority, reason, assisted,
                        created_at)
                values (?, ?, ?, ?, ?, ?, ?::timestamptz) returning id""", Long.class,
                incidentId, actorId, from, to, reason, assisted, createdAt);
    }

    private long user(String fullName, Role role) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, ?, ?, now()) returning id""", Long.class,
                "s023a-" + System.nanoTime() + "@test.urbanpulse.dev", "x".repeat(60), fullName, role.name());
        createdUsers.add(id);
        return id;
    }
}
