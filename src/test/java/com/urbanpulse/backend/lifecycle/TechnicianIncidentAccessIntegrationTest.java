package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Ámbito real del técnico (spec incidents/011, criterios 3 y 6) contra PostgreSQL, con asignaciones, departamentos y
 * equipos de verdad: {@link AssignmentService} asigna, {@link StatusChangeService} empieza y el UserDirectory
 * real de identity da las pertenencias. Solo el usuario actual está simulado. Cada comprobación se repite después de
 * un cambio con las "sesiones" abiertas: la interfaz no guarda nada entre llamadas.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.urbanpulse.backend.lifecycle.TechnicianIncidentAccessIntegrationTest$StatementCounter")
class TechnicianIncidentAccessIntegrationTest {

    private static final AtomicLong NEXT_USER = new AtomicLong(17_000);
    private static final AtomicLong NEXT_NAME = new AtomicLong();
    private static final String REASON = "Es de alumbrado";
    private static final long MISSING = 987_654_321L;

    @Autowired
    private TechnicianIncidentAccess access;

    @Autowired
    private AssignmentService assignmentService;

    @Autowired
    private StatusChangeService statusChangeService;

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
    void canSee_followsTheActiveAssignmentDepartment_includingSeveralNoneAndUnassigned() {
        // given (criterio 3): una en A, una en B, una sin asignar
        long departmentA = department();
        long departmentB = department();
        long technicianA = technicianIn(departmentA);
        long technicianB = technicianIn(departmentB);
        long technicianBoth = technicianIn(departmentA, departmentB);
        long technicianNone = technicianIn();
        long inA = incidentIn(IncidentStatus.VALIDATED);
        long inB = incidentIn(IncidentStatus.VALIDATED);
        long unassigned = incidentIn(IncidentStatus.VALIDATED);
        assign(inA, departmentA, null, null);
        assign(inB, departmentB, null, null);

        // when / then
        assertThat(access.canSee(technicianA, inA)).isTrue();
        assertThat(access.canSee(technicianA, inB)).isFalse();
        assertThat(access.canSee(technicianB, inB)).isTrue();
        assertThat(access.canSee(technicianBoth, inA)).isTrue();
        assertThat(access.canSee(technicianBoth, inB)).isTrue();
        assertThat(access.canSee(technicianNone, inA)).isFalse();
        for (long technician : new long[] {technicianA, technicianB, technicianBoth, technicianNone}) {
            assertThat(access.canSee(technician, unassigned)).as("sin asignación, nadie").isFalse();
        }
        List<Long> all = List.of(inA, inB, unassigned, MISSING);
        assertThat(access.visibleAmong(technicianA, all)).containsExactlyInAnyOrder(inA);
        assertThat(access.visibleAmong(technicianBoth, all)).containsExactlyInAnyOrder(inA, inB);
        assertThat(access.visibleAmong(technicianNone, all)).isEmpty();
    }

    @Test
    void unknownIds_giveFalseOrAreLeftOutWithoutException() {
        // given
        long technician = technicianIn(department());

        // when / then
        assertThat(access.canSee(technician, MISSING)).isFalse();
        assertThat(access.canContribute(technician, MISSING)).isFalse();
        assertThat(access.visibleAmong(technician, List.of(MISSING))).isEmpty();
    }

    @Test
    void reassignment_withOpenSessions_movesTheScopeOnTheNextCall() {
        // given: asignada a A; los dos técnicos "tienen sesión" porque la interfaz se consulta en cada petición
        long departmentA = department();
        long departmentB = department();
        long technicianA = technicianIn(departmentA);
        long technicianB = technicianIn(departmentB);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, null);
        assertThat(access.canSee(technicianA, incidentId)).isTrue();
        assertThat(access.canSee(technicianB, incidentId)).isFalse();

        // when: el operador la reasigna a B
        assign(incidentId, departmentB, null, null);

        // then: con la misma instancia de la interfaz, la decisión ya es la nueva (criterio 3)
        assertThat(access.canSee(technicianA, incidentId)).isFalse();
        assertThat(access.canSee(technicianB, incidentId)).isTrue();
        assertThat(access.visibleAmong(technicianA, List.of(incidentId))).isEmpty();
        assertThat(access.visibleAmong(technicianB, List.of(incidentId))).containsExactly(incidentId);
    }

    @Test
    void technicianLeavingTheDepartment_stopsSeeingAndContributingOnTheNextCall() {
        // given: designado en A
        long departmentA = department();
        long technician = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, technician, null);
        assertThat(access.canSee(technician, incidentId)).isTrue();
        assertThat(access.canContribute(technician, incidentId)).isTrue();

        // when: el administrador le quita el departamento
        jdbc.update("delete from user_departments where user_id = ? and department_id = ?", technician, departmentA);

        // then: ni ve ni aporta, aunque siga siendo el designado (decisión de José: también se mira el departamento)
        assertThat(access.canSee(technician, incidentId)).isFalse();
        assertThat(access.canContribute(technician, incidentId)).isFalse();
    }

    @Test
    void canContribute_beforeStart_assignedOnlyToTheDepartment_nobody() {
        // given
        long departmentA = department();
        long one = technicianIn(departmentA);
        long two = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, null);

        // when / then: la ven, pero no aporta ninguno
        assertThat(access.canSee(one, incidentId)).isTrue();
        assertThat(access.canContribute(one, incidentId)).isFalse();
        assertThat(access.canContribute(two, incidentId)).isFalse();
    }

    @Test
    void canContribute_beforeStart_designatedTechnician_onlyThatOne() {
        // given
        long departmentA = department();
        long designee = technicianIn(departmentA);
        long other = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, designee, null);

        // when / then
        assertThat(access.canContribute(designee, incidentId)).isTrue();
        assertThat(access.canSee(other, incidentId)).isTrue();
        assertThat(access.canContribute(other, incidentId)).isFalse();
    }

    @Test
    void canContribute_beforeStart_designatedTeam_followsTheCurrentMembers() {
        // given: equipo de dos; el tercer técnico del departamento no pertenece
        long departmentA = department();
        long leaving = technicianIn(departmentA);
        long staying = technicianIn(departmentA);
        long joining = technicianIn(departmentA);
        long team = teamIn(departmentA, leaving, staying);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, team);
        assertThat(access.canContribute(leaving, incidentId)).isTrue();
        assertThat(access.canContribute(staying, incidentId)).isTrue();
        assertThat(access.canContribute(joining, incidentId)).isFalse();

        // when: uno sale del equipo y otro entra, con las sesiones abiertas
        jdbc.update("delete from team_members where team_id = ? and user_id = ?", team, leaving);
        jdbc.update("insert into team_members (team_id, user_id) values (?, ?)", team, joining);

        // then: la siguiente petición ya usa los miembros actuales (criterio 6)
        assertThat(access.canContribute(leaving, incidentId)).isFalse();
        assertThat(access.canSee(leaving, incidentId)).as("sigue en el departamento: la ve").isTrue();
        assertThat(access.canContribute(joining, incidentId)).isTrue();
        assertThat(access.canContribute(staying, incidentId)).isTrue();
    }

    @Test
    void canContribute_beforeStart_teamMemberWhoLeftTheDepartment_isFalse() {
        // given
        long departmentA = department();
        long member = technicianIn(departmentA);
        long team = teamIn(departmentA, member);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, team);
        assertThat(access.canContribute(member, incidentId)).isTrue();

        // when
        jdbc.update("delete from user_departments where user_id = ? and department_id = ?", member, departmentA);

        // then
        assertThat(access.canSee(member, incidentId)).isFalse();
        assertThat(access.canContribute(member, incidentId)).isFalse();
    }

    @Test
    void canContribute_afterStart_onlyWhoStartedIt_notTheDesignatedTeamNorTheDepartment() {
        // given: equipo de dos; el primero la empieza
        long departmentA = department();
        long starter = technicianIn(departmentA);
        long teammate = technicianIn(departmentA);
        long colleague = technicianIn(departmentA);
        long team = teamIn(departmentA, starter, teammate);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, team);
        start(incidentId, starter);

        // when / then
        assertThat(access.canContribute(starter, incidentId)).isTrue();
        assertThat(access.canContribute(teammate, incidentId)).isFalse();
        assertThat(access.canContribute(colleague, incidentId)).isFalse();
        assertThat(access.canSee(teammate, incidentId)).isTrue();

        // when: quien la empezó sale del departamento
        jdbc.update("delete from user_departments where user_id = ? and department_id = ?", starter, departmentA);

        // then: deja de aportar y de verla, y no se la queda nadie más
        assertThat(access.canSee(starter, incidentId)).isFalse();
        assertThat(access.canContribute(starter, incidentId)).isFalse();
        assertThat(access.canContribute(teammate, incidentId)).isFalse();
    }

    @Test
    void canContribute_reopenedButNotReassigned_onlyWhoStartedIt() {
        // given: empezada y reabierta sin volver a asignarla (decisión de José: manda la asignación, no el estado)
        long departmentA = department();
        long starter = technicianIn(departmentA);
        long other = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, null);
        start(incidentId, starter);
        jdbc.update("update incidents set status = ? where id = ?", IncidentStatus.REOPENED.name(), incidentId);

        // when / then
        assertThat(access.canContribute(starter, incidentId)).isTrue();
        assertThat(access.canContribute(other, incidentId)).isFalse();
    }

    @Test
    void canContribute_reassignedInProgress_startsOverWithTheNewDesignation() {
        // given: la empezó el primero y el operador la reasigna, designando a otro técnico
        long departmentA = department();
        long starter = technicianIn(departmentA);
        long newDesignee = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, null);
        start(incidentId, starter);
        assertThat(access.canContribute(starter, incidentId)).isTrue();

        // when
        assign(incidentId, departmentA, newDesignee, null);

        // then: con la sesión abierta, el primero deja de aportar y el designado nuevo puede (aún sin :start)
        assertThat(access.canContribute(starter, incidentId)).isFalse();
        assertThat(access.canContribute(newDesignee, incidentId)).isTrue();
    }

    @Test
    void visibleAmong_acceptsTheMaxBatch_rejectsOneMore_andUsesTheSameStatementsForOneIdOrMany() {
        // given
        long departmentA = department();
        long technician = technicianIn(departmentA);
        long incidentId = incidentIn(IncidentStatus.VALIDATED);
        assign(incidentId, departmentA, null, null);
        List<Long> one = List.of(incidentId);
        List<Long> many = new ArrayList<>(LongStream.range(1, TechnicianIncidentAccess.MAX_IDS_PER_CALL).boxed().toList());
        many.add(incidentId);

        // when
        Set<Long> visibleOne = StatementCounter.counting(() -> access.visibleAmong(technician, one));
        long statementsForOne = StatementCounter.last();
        Set<Long> visibleMany = StatementCounter.counting(() -> access.visibleAmong(technician, many));
        long statementsForMany = StatementCounter.last();

        // then: sin N+1: las mismas sentencias para 1 id que para 1.001 (el contador cuenta algo)
        assertThat(many).hasSize(TechnicianIncidentAccess.MAX_IDS_PER_CALL);
        assertThat(visibleOne).containsExactly(incidentId);
        assertThat(visibleMany).containsExactly(incidentId);
        assertThat(statementsForOne).isPositive();
        assertThat(statementsForMany).isEqualTo(statementsForOne);
        List<Long> oneMore = LongStream.rangeClosed(1, TechnicianIncidentAccess.MAX_IDS_PER_CALL + 1L).boxed().toList();
        assertThatThrownBy(() -> access.visibleAmong(technician, oneMore)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void visibleAmong_appliesTheSameRuleAsTheTray_incidentIdsAssignedTo() {
        // given: varias incidencias entre tres departamentos, con una reasignada y una sin asignar
        long departmentA = department();
        long departmentB = department();
        long departmentC = department();
        long technicianA = technicianIn(departmentA);
        long technicianAB = technicianIn(departmentA, departmentB);
        long technicianC = technicianIn(departmentC);
        long technicianNone = technicianIn();
        List<Long> incidents = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            incidents.add(incidentIn(IncidentStatus.VALIDATED));
        }
        assign(incidents.get(0), departmentA, null, null);
        assign(incidents.get(1), departmentA, null, null);
        assign(incidents.get(2), departmentB, null, null);
        assign(incidents.get(3), departmentC, null, null);
        assign(incidents.get(4), departmentA, null, null);
        assign(incidents.get(4), departmentC, null, null);   // reasignada: ya no es de A
        // incidents.get(5) queda sin asignar

        // when / then: la unión de la bandeja de sus departamentos es lo que dice visibleAmong sobre el mismo lote
        for (long technician : new long[] {technicianA, technicianAB, technicianC, technicianNone}) {
            Set<Long> tray = new HashSet<>();
            for (long department : jdbc.queryForList(
                    "select department_id from user_departments where user_id = ?", Long.class, technician)) {
                tray.addAll(assignmentService.incidentIdsAssignedTo(department));
            }
            assertThat(access.visibleAmong(technician, incidents)).as("técnico %d", technician).isEqualTo(tray);
        }
        assertThat(access.visibleAmong(technicianAB, incidents)).hasSize(3);
    }

    // ---- datos de prueba ----

    private long department() {
        long id = jdbc.queryForObject("insert into departments (name, active) values (?, true) returning id",
                Long.class, "Spec i011 " + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet());
        createdDepartments.add(id);
        return id;
    }

    private long technicianIn(long... departmentIds) {
        long id = jdbc.queryForObject("""
                insert into users (email, password_hash, full_name, role, created_at)
                values (?, ?, 'Técnico de prueba', 'TECHNICIAN', now()) returning id""", Long.class,
                "tecnico-i011-" + System.nanoTime() + "-" + NEXT_NAME.incrementAndGet() + "@test.urbanpulse.dev",
                "x".repeat(60));
        for (long departmentId : departmentIds) {
            jdbc.update("insert into user_departments (user_id, department_id) values (?, ?)", id, departmentId);
        }
        createdUsers.add(id);
        return id;
    }

    private long teamIn(long departmentId, long... members) {
        long id = jdbc.queryForObject("insert into teams (department_id, name, active) values (?, ?, true) returning id",
                Long.class, departmentId, "Equipo i011 " + NEXT_NAME.incrementAndGet());
        for (long member : members) {
            jdbc.update("insert into team_members (team_id, user_id) values (?, ?)", id, member);
        }
        createdTeams.add(id);
        return id;
    }

    private long incidentIn(IncidentStatus status) {
        when(currentUserService.currentUserId()).thenReturn(NEXT_USER.incrementAndGet());
        long incidentId = incidentService.create(new ReportIncidentCommand(
                "Farola apagada", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        jdbc.update("update incidents set status = ? where id = ?", status.name(), incidentId);
        return incidentId;
    }

    private void assign(long incidentId, long departmentId, Long technicianId, Long teamId) {
        LifecycleTestUsers.asUser(currentUserService, NEXT_USER.incrementAndGet(), Role.OPERATOR);
        assignmentService.assign(incidentId, departmentId, technicianId, teamId, REASON);
    }

    private void start(long incidentId, long technicianId) {
        LifecycleTestUsers.asUser(currentUserService, technicianId, Role.TECHNICIAN);
        statusChangeService.start(incidentId);
    }

    /** Cuenta las sentencias SQL que prepara Hibernate en el hilo que llama a {@link #counting}, y solo en él. */
    public static class StatementCounter implements StatementInspector {
        private static final ThreadLocal<long[]> COUNT = new ThreadLocal<>();
        private static long last;

        static <T> T counting(Supplier<T> action) {
            COUNT.set(new long[1]);
            try {
                return action.get();
            } finally {
                last = COUNT.get()[0];
                COUNT.remove();
            }
        }

        static long last() {
            return last;
        }

        @Override
        public String inspect(String sql) {
            long[] count = COUNT.get();
            if (count != null) {
                count[0]++;
            }
            return sql;
        }
    }
}
