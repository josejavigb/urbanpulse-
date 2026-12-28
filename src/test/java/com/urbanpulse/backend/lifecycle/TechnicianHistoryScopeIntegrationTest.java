package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Las lecturas de lifecycle por id de incidencia respetan el ámbito del técnico (spec incidents/011, "Impacto en otros
 * módulos"): los historiales de estados, asignaciones y prioridad dan el mismo 404 que el detalle fuera de su ámbito. La prioridad
 * sugerida no la lee (403, spec lifecycle/023). Operador y administrador siguen leyendo cualquiera. HTTP completo, con la interfaz real de lifecycle.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TechnicianHistoryScopeIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(19_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final List<String> READS = List.of("status-changes", "assignments", "priority-changes");
    private static final String SUGGESTION = "priority-suggestion";   // solo OPERATOR (spec lifecycle/023)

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
    void reads_asTechnicianOutOfScope_return404LikeTheDetail_andInScopeReturn200() throws Exception {
        // given: asignada a A
        long departmentA = department();
        long departmentB = department();
        long inScope = technicianIn(departmentA);
        long outOfScope = technicianIn(departmentB);
        long incidentId = incidentIn();
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assignmentService.assign(incidentId, departmentA, null, null, "Es de alumbrado");

        // when / then: fuera de su ámbito, 404 INCIDENT_NOT_FOUND en las tres lecturas
        LifecycleTestUsers.asUser(currentUserService, outOfScope, Role.TECHNICIAN);
        for (String read : READS) {
            MvcResult result = read(incidentId, read);
            assertThat(result.getResponse().getStatus()).as(read).isEqualTo(404);
            assertThat((String) JsonPath.read(result.getResponse().getContentAsString(), "$.code"))
                    .as(read).isEqualTo("INCIDENT_NOT_FOUND");
        }

        // when / then: dentro de su ámbito, 200
        LifecycleTestUsers.asUser(currentUserService, inScope, Role.TECHNICIAN);
        for (String read : READS) {
            assertThat(read(incidentId, read).getResponse().getStatus()).as(read).isEqualTo(200);
        }
        assertThat(read(incidentId, SUGGESTION).getResponse().getStatus()).isEqualTo(403);
        LifecycleTestUsers.asUser(currentUserService, outOfScope, Role.TECHNICIAN);
        assertThat(read(incidentId, SUGGESTION).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void reads_unassignedIncident_areNotFoundForAnyTechnicianButOpenForOperatorAndAdmin() throws Exception {
        // given: sin asignación vigente no la ve ningún técnico
        long technician = technicianIn(department());
        long incidentId = incidentIn();

        // when / then
        LifecycleTestUsers.asUser(currentUserService, technician, Role.TECHNICIAN);
        for (String read : READS) {
            assertThat(read(incidentId, read).getResponse().getStatus()).as(read).isEqualTo(404);
        }
        assertThat(read(incidentId, SUGGESTION).getResponse().getStatus()).isEqualTo(403);
        for (Role role : new Role[] {Role.OPERATOR, Role.ADMIN}) {
            LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), role);
            for (String read : READS) {
                assertThat(read(incidentId, read).getResponse().getStatus()).as(role + " " + read).isEqualTo(200);
            }
            assertThat(read(incidentId, SUGGESTION).getResponse().getStatus()).as(role.name())
                    .isEqualTo(role == Role.OPERATOR ? 200 : 403);
        }
    }

    private MvcResult read(long incidentId, String read) throws Exception {
        return mvc.perform(get("/api/v1/incidents/" + incidentId + "/" + read)).andReturn();
    }

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec i011 historiales " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long departmentId) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-i011h-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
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
