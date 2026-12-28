package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMember;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * El correo de un usuario (spec identity/009, criterios 1 a 3) y los departamentos de los técnicos (spec
 * identity/011, criterios 1 a 5) y los equipos (spec identity/014, criterios 27 a 29) para otros módulos. Cada test se
 * deshace al terminar.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DatabaseUserDirectoryIntegrationTest {

    @Autowired
    private UserDirectory directory;

    @Autowired
    private UserRepository users;

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private UserDepartmentRepository memberships;

    @Autowired
    private TeamRepository teams;

    @Autowired
    private TeamMemberRepository teamMembers;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void emailOf_registeredUser_returnsNormalizedEmail() {
        // given: se registra con espacios y mayúsculas
        Long id = users.saveAndFlush(User.register("  Persona@Ejemplo.ES ", "hash", "Persona", Role.CITIZEN,
                Instant.now())).getId();

        // when / then: criterio 1
        assertThat(directory.emailOf(id)).contains("persona@ejemplo.es");
    }

    @Test
    void nameOf_registeredUser_returnsFullName() {
        // given
        Long id = users.saveAndFlush(User.register("nombre@ejemplo.es", "hash", "Ana Pérez", Role.OPERATOR,
                Instant.now())).getId();

        // when / then: spec shared/005, criterio 9
        assertThat(directory.nameOf(id)).contains("Ana Pérez");
    }

    @Test
    void roleOf_registeredUser_returnsItsRoleAndUnknownOrNullIsEmpty() {
        // given: spec shared/004, criterio 18
        Long id = users.saveAndFlush(User.register("rol@ejemplo.es", "hash", "Rol", Role.TECHNICIAN,
                Instant.now())).getId();
        RequestContextHolder.resetRequestAttributes();

        // when / then: sin petición en curso, como desde un listener
        assertThat(directory.roleOf(id)).contains(Role.TECHNICIAN);
        assertThat(directory.roleOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.roleOf(null)).isEmpty();
    }

    @Test
    void nameOf_unknownIdOrNull_isEmpty() {
        // when / then: criterio 9
        assertThat(directory.nameOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.nameOf(null)).isEmpty();
    }

    @Test
    void nameOf_outsideAnHttpRequest_works() {
        // given: como desde un listener, sin petición en curso (criterio 10)
        Long id = users.saveAndFlush(User.register("listener-nombre@ejemplo.es", "hash", "Listener", Role.TECHNICIAN,
                Instant.now())).getId();
        RequestContextHolder.resetRequestAttributes();

        // when / then
        assertThat(directory.nameOf(id)).contains("Listener");
    }

    @Test
    void emailOf_unknownIdOrNull_isEmpty() {
        // when / then: criterio 2
        assertThat(directory.emailOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.emailOf(null)).isEmpty();
    }

    @Test
    void emailOf_outsideAnHttpRequest_works() {
        // given: como desde un listener, sin petición en curso. El test web de Spring crea una petición simulada en
        // cada test; se quita aquí (Spring la limpia al terminar)
        Long id = users.saveAndFlush(User.register("listener@ejemplo.es", "hash", "Listener", Role.OPERATOR,
                Instant.now())).getId();
        RequestContextHolder.resetRequestAttributes();
        assertThat(RequestContextHolder.getRequestAttributes()).isNull();

        // when / then: criterio 3, no lee el usuario actual ni exige rol
        assertThat(directory.emailOf(id)).contains("listener@ejemplo.es");
    }

    @Test
    void departmentIdsOf_technicianInTwoActiveDepartmentsAndOneInactive_returnsTheActiveOnes() {
        // given: criterios 1 y 3 de identity/011
        Long technician = user(Role.TECHNICIAN);
        Long first = department(true);
        Long second = department(true);
        Long inactive = department(false);
        join(technician, first, second, inactive);

        // when / then
        assertThat(directory.departmentIdsOf(technician)).containsExactlyInAnyOrder(first, second);
    }

    @Test
    void departmentIdsOf_withoutDepartmentsNotATechnicianUnknownOrNull_isEmpty() {
        // given: criterio 2 de identity/011. El operador tiene una fila que la API no crearía, y aun así no cuenta
        Long technicianWithout = user(Role.TECHNICIAN);
        Long operator = user(Role.OPERATOR);
        join(operator, department(true));

        // when / then
        assertThat(directory.departmentIdsOf(technicianWithout)).isEmpty();
        assertThat(directory.departmentIdsOf(operator)).isEmpty();
        assertThat(directory.departmentIdsOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.departmentIdsOf(null)).isEmpty();
    }

    @Test
    void technicianIdsIn_activeDepartmentWithThreeTechnicians_returnsThem() {
        // given: criterio 4 de identity/011
        Long department = department(true);
        Long a = user(Role.TECHNICIAN);
        Long b = user(Role.TECHNICIAN);
        Long c = user(Role.TECHNICIAN);
        for (Long technician : new Long[] {a, b, c}) {
            join(technician, department);
        }

        // when / then
        assertThat(directory.technicianIdsIn(department)).containsExactlyInAnyOrder(a, b, c);
    }

    @Test
    void technicianIdsIn_emptyInactiveUnknownOrNull_isEmpty() {
        // given: criterio 4 de identity/011
        Long inactive = department(false);
        join(user(Role.TECHNICIAN), inactive);

        // when / then
        assertThat(directory.technicianIdsIn(department(true))).isEmpty();
        assertThat(directory.technicianIdsIn(inactive)).isEmpty();
        assertThat(directory.technicianIdsIn(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.technicianIdsIn(null)).isEmpty();
    }

    @Test
    void departmentsAndTechnicians_outsideAnHttpRequest_work() {
        // given: criterio 5 de identity/011, como desde un listener
        Long technician = user(Role.TECHNICIAN);
        Long department = department(true);
        join(technician, department);
        RequestContextHolder.resetRequestAttributes();
        assertThat(RequestContextHolder.getRequestAttributes()).isNull();

        // when / then: no lee el usuario actual ni exige rol
        assertThat(directory.departmentIdsOf(technician)).containsExactly(department);
        assertThat(directory.technicianIdsIn(department)).containsExactly(technician);
    }

    @Test
    void teamOfAnActiveDepartment_returnsItsDepartmentAndItsThreeMembers() {
        // given: criterios 27 y 28
        Long department = department(true);
        Long team = team(department, true);
        Long a = technicianIn(department);
        Long b = technicianIn(department);
        Long c = technicianIn(department);
        addMembers(team, a, b, c);

        // when / then
        assertThat(directory.departmentOfTeam(team)).contains(department);
        assertThat(directory.memberIdsOf(team)).containsExactlyInAnyOrder(a, b, c);
    }

    @Test
    void memberIdsOf_aMemberWhoLostTheDepartment_doesNotCount() {
        // given: criterio 28, a uno se le quitó el departamento por SQL
        Long department = department(true);
        Long team = team(department, true);
        Long kept = technicianIn(department);
        Long gone = technicianIn(department);
        addMembers(team, kept, gone);
        jdbc.update("DELETE FROM user_departments WHERE user_id = ?", gone);

        // when / then
        assertThat(directory.memberIdsOf(team)).containsExactly(kept);
    }

    @Test
    void teamWithoutMembers_returnsItsDepartmentAndNoMembers() {
        // given: criterio 28
        Long department = department(true);
        Long team = team(department, true);

        // when / then
        assertThat(directory.departmentOfTeam(team)).contains(department);
        assertThat(directory.memberIdsOf(team)).isEmpty();
    }

    @Test
    void teamDeactivatedOrOfADeactivatedDepartmentUnknownOrNull_isEmpty() {
        // given: criterios 27 y 28
        Long active = department(true);
        Long deactivatedTeam = team(active, false);
        addMembers(deactivatedTeam, technicianIn(active));
        Long inactive = department(true);
        Long teamOfInactive = team(inactive, true);
        addMembers(teamOfInactive, technicianIn(inactive));
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", inactive);

        // when / then
        for (Long team : new Long[] {deactivatedTeam, teamOfInactive, Long.MAX_VALUE, null}) {
            assertThat(directory.departmentOfTeam(team)).isEmpty();
            assertThat(directory.memberIdsOf(team)).isEmpty();
        }
    }

    @Test
    void teams_outsideAnHttpRequest_work() {
        // given: criterio 29, como desde un listener
        Long department = department(true);
        Long team = team(department, true);
        Long technician = technicianIn(department);
        addMembers(team, technician);
        RequestContextHolder.resetRequestAttributes();
        assertThat(RequestContextHolder.getRequestAttributes()).isNull();

        // when / then: no lee el usuario actual ni exige rol
        assertThat(directory.departmentOfTeam(team)).contains(department);
        assertThat(directory.memberIdsOf(team)).containsExactly(technician);
    }

    @Test
    void teamNameOf_activeOrDeactivatedTeam_returnsItsName() {
        // given: spec lifecycle/023, el historial nombra también a los equipos dados de baja
        Long department = department(true);
        Long active = team(department, true);
        Long deactivated = team(department, false);

        // when / then
        assertThat(directory.teamNameOf(active)).contains(teams.findById(active).orElseThrow().getName());
        assertThat(directory.teamNameOf(deactivated)).contains(teams.findById(deactivated).orElseThrow().getName());
    }

    @Test
    void teamNameOf_unknownIdOrNull_isEmpty() {
        // when / then: spec lifecycle/023
        assertThat(directory.teamNameOf(Long.MAX_VALUE)).isEmpty();
        assertThat(directory.teamNameOf(null)).isEmpty();
    }

    private Long team(Long departmentId, boolean active) {
        Team team = Team.create(departmentId, "Equipo " + UUID.randomUUID());
        if (!active) {
            team.deactivate();
        }
        return teams.saveAndFlush(team).getId();
    }

    private Long technicianIn(Long departmentId) {
        Long technician = user(Role.TECHNICIAN);
        join(technician, departmentId);
        return technician;
    }

    private void addMembers(Long teamId, Long... userIds) {
        for (Long userId : userIds) {
            teamMembers.saveAndFlush(TeamMember.of(teamId, userId));
        }
    }

    private Long user(Role role) {
        return users.saveAndFlush(User.register("user-" + UUID.randomUUID() + "@ejemplo.es", "hash", "Persona", role,
                Instant.now())).getId();
    }

    private Long department(boolean active) {
        Department department = Department.create("Departamento " + UUID.randomUUID());
        if (!active) {
            department.deactivate();
        }
        return departments.saveAndFlush(department).getId();
    }

    private void join(Long userId, Long... departmentIds) {
        for (Long departmentId : departmentIds) {
            memberships.saveAndFlush(UserDepartment.of(userId, departmentId));
        }
    }
}
