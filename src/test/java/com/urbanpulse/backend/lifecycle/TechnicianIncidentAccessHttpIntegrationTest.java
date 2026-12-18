package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.ArrayList;
import java.util.List;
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
 * Los endpoints de incidents con la implementación real de lifecycle (spec incidents/011, criterios 1, 2, 3 y 6), sin
 * dobles de la interfaz: detalle y comentarios (listar y aportar) con un técnico fuera de ámbito, uno que la ve pero no
 * puede aportar y el designado, y la reasignación con las sesiones abiertas. Asignación y departamentos son de verdad;
 * solo el usuario actual está simulado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TechnicianIncidentAccessHttpIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(21_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private JdbcTemplate jdbc;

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
    void detailAndComments_followTheRealAssignment_outOfScopeSeesButCannotContributeAndDesignee() throws Exception {
        // given: asignada al departamento A designando a un técnico; otro de A y uno de B
        long departmentA = department();
        long departmentB = department();
        long designee = technicianIn(departmentA);
        long colleague = technicianIn(departmentA);
        long outsider = technicianIn(departmentB);
        long incidentId = incidentIn();
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assignmentService.assign(incidentId, departmentA, designee, null, "Es de alumbrado");

        // when / then (criterio 1 y 2): fuera de su ámbito, 404 INCIDENT_NOT_FOUND en detalle, listado y alta
        asUser(outsider, Role.TECHNICIAN);
        assertNotFound(detail(incidentId));
        assertNotFound(comments(incidentId));
        assertNotFound(comment(incidentId, "No debería entrar"));
        assertThat(commentsOf(incidentId)).isZero();

        // when / then (criterio 6): quien la ve sin ser el designado lee, pero al aportar recibe 403 y no se guarda nada
        asUser(colleague, Role.TECHNICIAN);
        assertThat(detail(incidentId).getResponse().getStatus()).isEqualTo(200);
        assertThat(comments(incidentId).getResponse().getStatus()).isEqualTo(200);
        MvcResult forbidden = comment(incidentId, "Yo no soy el designado");
        assertThat(forbidden.getResponse().getStatus()).isEqualTo(403);
        assertThat((String) JsonPath.read(forbidden.getResponse().getContentAsString(), "$.code")).isEqualTo("FORBIDDEN");
        assertThat(commentsOf(incidentId)).isZero();

        // when / then: el designado aporta
        asUser(designee, Role.TECHNICIAN);
        assertThat(comment(incidentId, "Voy esta tarde").getResponse().getStatus()).isEqualTo(201);
        assertThat(commentsOf(incidentId)).isEqualTo(1);
    }

    @Test
    void reassignment_withOpenSessions_movesDetailAndCommentsToTheNewDepartment() throws Exception {
        // given: asignada a A, al departamento entero, sin designar
        long departmentA = department();
        long departmentB = department();
        long inA = technicianIn(departmentA);
        long inB = technicianIn(departmentB);
        long incidentId = incidentIn();
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assignmentService.assign(incidentId, departmentA, null, null, "Es de alumbrado");
        asUser(inA, Role.TECHNICIAN);
        assertThat(detail(incidentId).getResponse().getStatus()).isEqualTo(200);
        asUser(inB, Role.TECHNICIAN);
        assertNotFound(detail(incidentId));

        // when: el operador la reasigna a B
        asUser(NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assignmentService.assign(incidentId, departmentB, null, null, "Es de parques");

        // then (criterio 3): cada uno con su sesión, la decisión ya es la nueva
        asUser(inA, Role.TECHNICIAN);
        assertNotFound(detail(incidentId));
        assertNotFound(comments(incidentId));
        asUser(inB, Role.TECHNICIAN);
        assertThat(detail(incidentId).getResponse().getStatus()).isEqualTo(200);
        // asignada solo al departamento y sin :start, nadie aporta (criterio 6), ni siquiera quien la ve
        assertThat(comment(incidentId, "Nadie aporta todavía").getResponse().getStatus()).isEqualTo(403);
        assertThat(commentsOf(incidentId)).isZero();
    }

    private static void assertNotFound(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("INCIDENT_NOT_FOUND");
    }

    private MvcResult detail(long incidentId) throws Exception {
        return mvc.perform(get("/api/v1/incidents/" + incidentId)).andReturn();
    }

    private MvcResult comments(long incidentId) throws Exception {
        return mvc.perform(get("/api/v1/incidents/" + incidentId + "/comments")).andReturn();
    }

    private MvcResult comment(long incidentId, String body) throws Exception {
        return mvc.perform(post("/api/v1/incidents/" + incidentId + "/comments")
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + body + "\"}")).andReturn();
    }

    private int commentsOf(long incidentId) {
        return jdbc.queryForObject("select count(*) from comments where incident_id = ?", Integer.class, incidentId);
    }

    private void asUser(long userId, Role role) {
        LifecycleTestUsers.asUser(currentUserService, userId, role);
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec i011 http " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-i011http-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        createdUsers.add(id);
        return id;
    }

    private long incidentIn() {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", IncidentStatus.VALIDATED.name(), incidentId);
        return incidentId;
    }
}
