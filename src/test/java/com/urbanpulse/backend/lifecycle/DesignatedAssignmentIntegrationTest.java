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
 * Asignar a un técnico o a un equipo de punta a punta (spec lifecycle/015, criterio 31 y parte B): HTTP, asignación,
 * avisos y :start, con el UserDirectory real de identity y sus equipos contra PostgreSQL. Técnicos, departamentos,
 * equipos y miembros se insertan con SQL; solo el usuario actual está simulado, como en el resto de lifecycle. Los
 * avisos llegan en otro hilo después del commit: se espera con Awaitility.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DesignatedAssignmentIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(15_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    private static final String REASON = "Es de alumbrado";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentUserService currentUserService;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<Long> createdDepartments = new ArrayList<>();
    private final List<Long> createdTeams = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdTeams.forEach(id -> jdbc.update("delete from team_members where team_id = ?", id));
        createdTeams.forEach(id -> jdbc.update("delete from teams where id = ?", id));
        createdUsers.forEach(id -> jdbc.update("delete from user_departments where user_id = ?", id));
        createdDepartments.forEach(id -> jdbc.update("delete from departments where id = ?", id));
        createdUsers.forEach(id -> jdbc.update("delete from users where id = ?", id));
    }

    @Test
    void assignToTechnician_notifiesOnlyHim_otherTechnicianGets403_designeeStarts() throws Exception {
        // given: dos técnicos en A
        long departmentA = department();
        long designee = technicianIn(departmentA);
        long other = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();

        // when: el operador la asigna a A con el técnico designado
        MvcResult assigned = assign(incidentId, departmentA, "\"technicianId\":" + designee);

        // then: solo él recibe el aviso (criterios 6 y 19)
        assertThat(assigned.getResponse().getStatus()).isEqualTo(200);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("designated_technician_id", designee)
                .containsEntry("technician_id", null);
        await().atMost(MAX_WAIT).until(() -> noticesOf(designee, incidentId) == 1);
        assertThat(noticesOf(other, incidentId)).isZero();

        // when / then: el otro técnico del departamento no puede empezarla (criterio 14)
        asUser(other, Role.TECHNICIAN);
        MvcResult byOther = start(incidentId);
        assertThat(byOther.getResponse().getStatus()).isEqualTo(403);
        assertThat(codeOf(byOther)).isEqualTo("FORBIDDEN");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);

        // when / then: el designado sí (criterio 13)
        asUser(designee, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.IN_PROGRESS);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("technician_id", designee);
    }

    @Test
    void assignWithTechnicianOfOtherDepartment_returns422AndChangesNothing() throws Exception {
        // given (criterio 8)
        long departmentA = department();
        long departmentB = department();
        long ofB = technicianIn(departmentB);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();

        // when
        MvcResult result = assign(incidentId, departmentA, "\"technicianId\":" + ofB);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("INVALID_TECHNICIAN");
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(assignmentsOf(incidentId)).isZero();
    }

    @Test
    void reassignWithoutTechnician_notifiesDepartment_anyTechnicianStarts() throws Exception {
        // given: asignada a A con T1 designado
        long departmentA = department();
        long first = technicianIn(departmentA);
        long second = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();
        assign(incidentId, departmentA, "\"technicianId\":" + first);
        await().atMost(MAX_WAIT).until(() -> noticesOf(first, incidentId) == 1);

        // when: se reasigna a A sin técnico
        assertThat(assign(incidentId, departmentA, null).getResponse().getStatus()).isEqualTo(200);

        // then: aviso a todo el departamento y la activa sin designado (criterios 11 y 20)
        await().atMost(MAX_WAIT).until(() -> noticesOf(second, incidentId) == 1 && noticesOf(first, incidentId) == 2);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("designated_technician_id", null);

        // when / then: cualquiera del departamento la empieza (criterio 16)
        asUser(second, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void assignToTeam_notifiesEachMember_nonMemberGets403_memberStarts() throws Exception {
        // given: equipo de A con dos miembros y un técnico de A fuera del equipo
        long departmentA = department();
        long member1 = technicianIn(departmentA);
        long member2 = technicianIn(departmentA);
        long outsider = technicianIn(departmentA);
        long team = teamIn(departmentA, member1, member2);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();

        // when
        MvcResult assigned = assign(incidentId, departmentA, "\"teamId\":" + team);

        // then: aviso a cada miembro y a nadie más
        assertThat(assigned.getResponse().getStatus()).isEqualTo(200);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("designated_team_id", team);
        await().atMost(MAX_WAIT).until(() -> noticesOf(member1, incidentId) == 1 && noticesOf(member2, incidentId) == 1);
        assertThat(noticesOf(outsider, incidentId)).isZero();

        // when / then: el que no es miembro, 403; un miembro, 200
        asUser(outsider, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(403);
        asUser(member2, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
        assertThat(activeAssignmentOf(incidentId)).containsEntry("technician_id", member2);
    }

    @Test
    void assignToTeamOfOtherDepartment_returns422InvalidTeam() throws Exception {
        // given (parte B)
        long departmentA = department();
        long departmentB = department();
        long teamOfB = teamIn(departmentB, technicianIn(departmentB));
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();

        // when
        MvcResult result = assign(incidentId, departmentA, "\"teamId\":" + teamOfB);

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(codeOf(result)).isEqualTo("INVALID_TEAM");
        assertThat(assignmentsOf(incidentId)).isZero();
    }

    @Test
    void teamDeactivatedWithOpenAssignment_everyoneGets403_reassignmentWorks() throws Exception {
        // given: asignada a un equipo que después se da de baja
        long departmentA = department();
        long member = technicianIn(departmentA);
        long team = teamIn(departmentA, member);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();
        assign(incidentId, departmentA, "\"teamId\":" + team);
        jdbc.update("update teams set active = false where id = ?", team);

        // when / then: nadie la puede empezar, ni siquiera el que era miembro
        asUser(member, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(403);
        assertThat(statusOf(incidentId)).isEqualTo(IncidentStatus.ASSIGNED);

        // when / then: el operador la reasigna al técnico y él la empieza
        asOperator();
        assertThat(assign(incidentId, departmentA, "\"technicianId\":" + member).getResponse().getStatus())
                .isEqualTo(200);
        asUser(member, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void reassignedWithSameToken_previousDesigneeGets403() throws Exception {
        // given (Q-4): designado T1; se reasigna a T2 con la sesión de T1 abierta
        long departmentA = department();
        long first = technicianIn(departmentA);
        long second = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();
        assign(incidentId, departmentA, "\"technicianId\":" + first);
        assign(incidentId, departmentA, "\"technicianId\":" + second);

        // when / then: la siguiente petición de T1 ya ve la asignación nueva
        asUser(first, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(403);
        asUser(second, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void memberWhoLeftTheTeam_gets403_andNewMemberStarts() throws Exception {
        // given (Q-4): cuentan los miembros actuales, no los de cuando se asignó
        long departmentA = department();
        long leaving = technicianIn(departmentA);
        long joining = technicianIn(departmentA);
        long team = teamIn(departmentA, leaving);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        asOperator();
        assign(incidentId, departmentA, "\"teamId\":" + team);
        jdbc.update("delete from team_members where team_id = ? and user_id = ?", team, leaving);
        jdbc.update("insert into team_members (team_id, user_id) values (?, ?)", team, joining);

        // when / then
        asUser(leaving, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(403);
        asUser(joining, Role.TECHNICIAN);
        assertThat(start(incidentId).getResponse().getStatus()).isEqualTo(200);
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec 015 " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-015-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        createdUsers.add(id);
        return id;
    }

    private long teamIn(long departmentId, long... members) {
        long id = jdbc.queryForObject("insert into teams (department_id, name, active) values (?, ?, true) returning id",
                Long.class, departmentId, "Equipo " + NEXT_NAME.incrementAndGet());
        for (long member : members) {
            jdbc.update("insert into team_members (team_id, user_id) values (?, ?)", id, member);
        }
        createdTeams.add(id);
        return id;
    }

    private void asOperator() {
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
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

    // designation: el fragmento JSON del técnico o del equipo, o null para asignar a todo el departamento
    private MvcResult assign(long incidentId, long departmentId, String designation) throws Exception {
        String extra = designation == null ? "" : "," + designation;
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":assign").contentType(MediaType.APPLICATION_JSON)
                .content("{\"departmentId\":" + departmentId + extra + ",\"reason\":\"" + REASON + "\"}")).andReturn();
    }

    private MvcResult start(long incidentId) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + ":start")).andReturn();
    }

    private static String codeOf(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
    }

    private IncidentStatus statusOf(long incidentId) {
        return IncidentStatus.valueOf(
                jdbc.queryForObject("select status from incidents where id = ?", String.class, incidentId));
    }

    private Map<String, Object> activeAssignmentOf(long incidentId) {
        return jdbc.queryForMap("""
                select department_id, technician_id, designated_technician_id, designated_team_id
                from assignments where incident_id = ? and ended_at is null""", incidentId);
    }

    private int assignmentsOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from assignments where incident_id = ?", Integer.class, incidentId);
    }

    private int noticesOf(long recipientId, long incidentId) {
        return jdbc.queryForObject("select count(*) from notifications where recipient_id = ? and incident_id = ?",
                Integer.class, recipientId, incidentId);
    }
}
