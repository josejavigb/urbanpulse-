package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.nio.charset.StandardCharsets;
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
 * Qué recibe cada rol en el historial (spec lifecycle/023, tabla "cambio a cambio"): la respuesta entera se compara
 * campo a campo. Los cambios se insertan por SQL para tener en una sola incidencia todas las filas de la tabla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HistoryByRoleIntegrationTest {

    // Actor tal como lo ve quien mira
    private static final String SELF = actor("SELF", null, null);
    private static final String REPORTER = actor("REPORTER", null, null);
    private static final String SYSTEM = actor("SYSTEM", null, null);
    private static final String HIDDEN_STAFF = actor("STAFF", null, null);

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
    private long citizen;
    private long operator;
    private long otherOperator;
    private long technician;
    private long otherTechnician;
    private long admin;
    private long incidentId;

    // Un cambio por cada fila de la tabla de la spec, del más antiguo al más reciente
    private Change requestInfo;
    private Change validate;
    private Change reject;
    private Change assign;
    private Change start;
    private Change reassign;
    private Change resolve;
    private Change close;
    private Change confirm;
    private Change deadline;
    private Change reopen;

    private int minute;

    @BeforeEach
    void createHistory() {
        department = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 023 historial " + System.nanoTime());
        citizen = user("Carmen Ruiz", Role.CITIZEN);
        operator = user("Ana López", Role.OPERATOR);
        otherOperator = user("Luis Gómez", Role.OPERATOR);
        technician = user("Marta Díaz", Role.TECHNICIAN);
        otherTechnician = user("Pedro Sanz", Role.TECHNICIAN);
        admin = user("Elena Mora", Role.ADMIN);
        for (long id : List.of(technician, otherTechnician)) {
            jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, department);
        }

        when(currentUserService.currentUserId()).thenReturn(citizen);
        incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = 'ASSIGNED' where id = ?", incidentId);
        jdbc.update("""
                insert into assignments (incident_id, department_id, assigned_by, started_at)
                values (?, ?, ?, now())""", incidentId, department, operator);

        requestInfo = change(operator, "REPORTED", "REPORTED", "Falta una foto");
        validate = change(operator, "REPORTED", "VALIDATED", "Datos completos");
        reject = change(operator, "VALIDATED", "REJECTED", "Duplicada");
        assign = change(operator, "VALIDATED", "ASSIGNED", "Llevar escalera");
        start = change(technician, "ASSIGNED", "IN_PROGRESS", null);
        reassign = change(operator, "IN_PROGRESS", "ASSIGNED", "Cambio de cuadrilla");
        resolve = change(technician, "IN_PROGRESS", "RESOLVED", "Farola cambiada");
        close = change(operator, "RESOLVED", "CLOSED", "Comprobado en la zona");
        confirm = change(citizen, "RESOLVED", "CLOSED", "Resolución confirmada por el ciudadano");
        deadline = change(null, "RESOLVED", "CLOSED", "Cierre automático por plazo: 7 días resuelta sin reabrir");
        reopen = change(citizen, "RESOLVED", "REOPENED", "Sigue apagada");
    }

    // Las filas de status_changes se quedan: la base de datos no deja borrarlas
    @AfterEach
    void cleanUp() {
        createdUsers.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        jdbc.update("delete from departments where id = ?", department);
        createdUsers.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @Test
    @Tag("regression")
    void history_asOwnerCitizen_seesNoNamesAndOnlyPublicReasons() throws Exception {
        // when
        String body = historyAs(citizen, Role.CITIZEN);

        // then
        assertExactly(page(
                item(reopen, SELF, reopen.reason()),
                item(deadline, SYSTEM, deadline.reason()),
                item(confirm, SELF, confirm.reason()),
                item(close, HIDDEN_STAFF, close.reason()),
                item(resolve, HIDDEN_STAFF, resolve.reason()),
                item(reassign, HIDDEN_STAFF, null),
                item(start, HIDDEN_STAFF, null),
                item(assign, HIDDEN_STAFF, null),
                item(reject, HIDDEN_STAFF, reject.reason()),
                item(validate, HIDDEN_STAFF, null),
                item(requestInfo, HIDDEN_STAFF, requestInfo.reason())), body);
    }

    @Test
    @Tag("regression")
    void history_asTechnician_seesNamesOfTheWorkAndItsInstructions() throws Exception {
        // when
        String body = historyAs(otherTechnician, Role.TECHNICIAN);

        // then
        String operatorName = actor("STAFF", "Ana López", null);
        String technicianName = actor("STAFF", "Marta Díaz", null);
        assertExactly(page(
                item(reopen, REPORTER, reopen.reason()),
                item(deadline, SYSTEM, deadline.reason()),
                item(confirm, REPORTER, confirm.reason()),
                item(close, HIDDEN_STAFF, close.reason()),
                item(resolve, technicianName, resolve.reason()),
                item(reassign, operatorName, reassign.reason()),
                item(start, technicianName, null),
                item(assign, operatorName, assign.reason()),
                item(reject, HIDDEN_STAFF, reject.reason()),
                item(validate, HIDDEN_STAFF, null),
                item(requestInfo, HIDDEN_STAFF, requestInfo.reason())), body);
    }

    @Test
    void history_asOperator_seesEveryNameRoleAndReason() throws Exception {
        assertExactly(fullPage(), historyAs(otherOperator, Role.OPERATOR));
    }

    @Test
    void history_asAdmin_seesEveryNameRoleAndReason() throws Exception {
        assertExactly(fullPage(), historyAs(admin, Role.ADMIN));
    }

    @Test
    void history_asTheOperatorWhoMadeTheChanges_returnsSelfWithoutNameOrRole() throws Exception {
        // when
        String body = historyAs(operator, Role.OPERATOR);

        // then
        String technicianActor = actor("STAFF", "Marta Díaz", "TECHNICIAN");
        assertExactly(page(
                item(reopen, REPORTER, reopen.reason()),
                item(deadline, SYSTEM, deadline.reason()),
                item(confirm, REPORTER, confirm.reason()),
                item(close, SELF, close.reason()),
                item(resolve, technicianActor, resolve.reason()),
                item(reassign, SELF, reassign.reason()),
                item(start, technicianActor, null),
                item(assign, SELF, assign.reason()),
                item(reject, SELF, reject.reason()),
                item(validate, SELF, validate.reason()),
                item(requestInfo, SELF, requestInfo.reason())), body);
    }

    @Test
    void history_ofAReturnedOne_hidesTheReasonOnlyFromTheCitizen() throws Exception {
        // given (spec 027, criterio 13)
        Change returned = change(technician, "IN_PROGRESS", "ASSIGNED", "Falta una pieza");

        // when / then: el técnico ve el nombre, sin el rol, como en el resto del trabajo
        assertThat(lastSeenBy(citizen, Role.CITIZEN)).isEqualTo(item(returned, HIDDEN_STAFF, null));
        assertThat(lastSeenBy(otherTechnician, Role.TECHNICIAN))
                .isEqualTo(item(returned, actor("STAFF", "Marta Díaz", null), "Falta una pieza"));
        for (Role role : List.of(Role.OPERATOR, Role.ADMIN)) {
            assertThat(lastSeenBy(role == Role.ADMIN ? admin : otherOperator, role))
                    .isEqualTo(item(returned, actor("STAFF", "Marta Díaz", "TECHNICIAN"), "Falta una pieza"));
        }
    }

    @Test
    void history_withAnEmployeeThatNoLongerExists_returnsStaffWithoutName() throws Exception {
        // given
        Change gone = change(Long.MAX_VALUE, "REOPENED", "ASSIGNED", "Vuelve a la cuadrilla");

        // when
        MvcResult result = history(otherOperator, Role.OPERATOR, "?pageSize=1");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("\"id\":" + gone.id(), "\"type\":\"STAFF\"", "\"name\":null", "\"role\":null");
    }

    @Test
    void history_asAuditor_returns403() throws Exception {
        // when
        MvcResult result = history(user("Iván Rey", Role.AUDITOR), Role.AUDITOR, "");

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentAsString()).contains("FORBIDDEN");
    }

    private String fullPage() {
        String operatorActor = actor("STAFF", "Ana López", "OPERATOR");
        String technicianActor = actor("STAFF", "Marta Díaz", "TECHNICIAN");
        return page(
                item(reopen, REPORTER, reopen.reason()),
                item(deadline, SYSTEM, deadline.reason()),
                item(confirm, REPORTER, confirm.reason()),
                item(close, operatorActor, close.reason()),
                item(resolve, technicianActor, resolve.reason()),
                item(reassign, operatorActor, reassign.reason()),
                item(start, technicianActor, null),
                item(assign, operatorActor, assign.reason()),
                item(reject, operatorActor, reject.reason()),
                item(validate, operatorActor, validate.reason()),
                item(requestInfo, operatorActor, requestInfo.reason()));
    }

    // El elemento más reciente, tal como llega
    private String lastSeenBy(long userId, Role role) throws Exception {
        String body = history(userId, role, "?pageSize=1").getResponse().getContentAsString(StandardCharsets.UTF_8);
        return body.substring(body.indexOf('[') + 1, body.lastIndexOf(']'));
    }

    private String historyAs(long userId, Role role) throws Exception {
        MvcResult result = history(userId, role, "");
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult history(long userId, Role role, String query) throws Exception {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
        return mvc.perform(get("/api/v1/incidents/" + incidentId + "/status-changes" + query)).andReturn();
    }

    // STRICT: un campo de más (un id de persona, por ejemplo) hace fallar el test
    private static void assertExactly(String expected, String body) throws JSONException {
        JSONAssert.assertEquals(expected, body, JSONCompareMode.STRICT);
    }

    private static String page(String... items) {
        return "{\"items\":[" + String.join(",", items) + "],\"nextPageToken\":null}";
    }

    private String item(Change change, String actor, String reason) {
        return """
                {"id":%d,"incidentId":%d,"actor":%s,"fromStatus":"%s","toStatus":"%s","reason":%s,"createdAt":"%s"}"""
                .formatted(change.id(), incidentId, actor, change.from(), change.to(), quoted(reason),
                        change.createdAt());
    }

    private static String actor(String type, String name, String role) {
        return "{\"type\":\"%s\",\"name\":%s,\"role\":%s}".formatted(type, quoted(name), quoted(role));
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private Change change(Long actorId, String from, String to, String reason) {
        String createdAt = "2026-01-01T10:%02d:00Z".formatted(++minute);
        long id = jdbc.queryForObject("""
                insert into status_changes (incident_id, actor_id, from_status, to_status, reason, created_at)
                values (?, ?, ?, ?, ?, ?::timestamptz) returning id""", Long.class,
                incidentId, actorId, from, to, reason, createdAt);
        return new Change(id, from, to, reason, createdAt);
    }

    private long user(String fullName, Role role) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, ?, ?, now()) returning id""", Long.class,
                "s023-" + System.nanoTime() + "@test.urbanpulse.dev", "x".repeat(60), fullName, role.name());
        createdUsers.add(id);
        return id;
    }

    private record Change(long id, String from, String to, String reason, String createdAt) {
    }
}
