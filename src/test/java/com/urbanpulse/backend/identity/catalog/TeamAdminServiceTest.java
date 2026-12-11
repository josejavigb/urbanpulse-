package com.urbanpulse.backend.identity.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.InvalidTeamMemberException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.TeamNameTakenException;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMember;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

/** Gestión de equipos por el ADMIN (spec identity/014, criterios 1 a 12, 17, 20 y 21). */
class TeamAdminServiceTest {

    private static final long ADMIN_ID = 1L;

    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TeamAdminService service = new TeamAdminService(teams, members, departments, users, memberships,
            currentUser, events);

    @BeforeEach
    void setUp() {
        when(currentUser.currentUserId()).thenReturn(ADMIN_ID);
        when(teams.saveAndFlush(any(Team.class))).then(invocation -> {
            Team team = invocation.getArgument(0);
            if (team.getId() == null) {
                ReflectionTestUtils.setField(team, "id", 40L);
            }
            return team;
        });
    }

    // --- Crear (criterios 1, 3 y 4)

    @Test
    void createTeam_inAnActiveDepartment_createsItActiveWithTheStrippedNameAndAuditsIt() {
        // given
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, true)));

        // when
        Team created = service.createTeam(4L, "  Brigada 1  ");

        // then
        verify(currentUser).requireAnyRole(Role.ADMIN);
        assertThat(created.getName()).isEqualTo("Brigada 1");
        assertThat(created.getDepartmentId()).isEqualTo(4L);
        assertThat(created.isActive()).isTrue();
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("TEAM_CREATED");
        assertThat(event.resourceType()).isEqualTo("TEAM");
        assertThat(event.resourceId()).isEqualTo(40L);
        assertThat(event.actorId()).isEqualTo(ADMIN_ID);
        assertThat(event.detail()).isEqualTo("Nombre: 'Brigada 1'. Departamento: 4");
    }

    @Test
    void createTeam_inADeactivatedDepartment_throwsInvalidDepartment() {
        // given: criterio 4
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThatThrownBy(() -> service.createTeam(4L, "Brigada")).isInstanceOf(InvalidDepartmentException.class);
        verify(teams, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }

    @Test
    void createTeam_inAnUnknownDepartment_throwsDepartmentNotFound() {
        // given: criterio 4
        when(departments.findForUpdateById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.createTeam(99L, "Brigada")).isInstanceOf(DepartmentNotFoundException.class);
        verifyNoInteractions(events);
    }

    @Test
    void createTeam_withANameTakenInTheDepartment_throwsNameTakenWithoutSaving() {
        // given: criterio 3, con otras mayúsculas y espacios; el repositorio compara sin mayúsculas
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, true)));
        when(teams.existsByDepartmentIdAndNameIgnoreCase(4L, "brigada 1")).thenReturn(true);

        // when / then
        assertThatThrownBy(() -> service.createTeam(4L, " brigada 1 ")).isInstanceOf(TeamNameTakenException.class);
        verify(teams, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }

    @Test
    void createTeam_whenTheUniqueIndexRejectsTheName_throwsNameTaken() {
        // given: criterio 3, dos altas a la vez: el índice único es la última defensa
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, true)));
        when(teams.saveAndFlush(any(Team.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"teams_department_name_key\""));

        // when / then
        assertThatThrownBy(() -> service.createTeam(4L, "Brigada")).isInstanceOf(TeamNameTakenException.class);
        verifyNoInteractions(events);
    }

    @Test
    void createTeam_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 19
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.createTeam(4L, "Brigada")).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(teams, departments, events);
    }

    // --- Renombrar (criterios 2, 3 y 17)

    @Test
    void renameTeam_withAnotherName_renamesItAndAuditsTheChange() {
        // given
        Team team = team(40L, 4L, "Brigada 1", true);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));

        // when
        Team renamed = service.renameTeam(40L, " Brigada norte ");

        // then
        assertThat(renamed.getName()).isEqualTo("Brigada norte");
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("TEAM_UPDATED");
        assertThat(event.resourceId()).isEqualTo(40L);
        assertThat(event.detail()).isEqualTo("Nombre: 'Brigada 1' → 'Brigada norte'");
    }

    @Test
    void renameTeam_withNullOrTheSameName_changesNothingAndDoesNotAudit() {
        // given: criterios 2 y 21
        Team team = team(40L, 4L, "Brigada 1", true);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));

        // when
        service.renameTeam(40L, null);
        service.renameTeam(40L, " Brigada 1 ");

        // then
        assertThat(team.getName()).isEqualTo("Brigada 1");
        verify(teams, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }

    @Test
    void renameTeam_toANameTakenInTheDepartment_throwsNameTaken() {
        // given: criterio 3, el de otro equipo del departamento, activo o de baja
        Team team = team(40L, 4L, "Brigada 1", true);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));
        when(teams.existsByDepartmentIdAndNameIgnoreCaseAndIdNot(4L, "BRIGADA 2", 40L)).thenReturn(true);

        // when / then
        assertThatThrownBy(() -> service.renameTeam(40L, "BRIGADA 2")).isInstanceOf(TeamNameTakenException.class);
        verify(teams, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }

    @Test
    void renameTeam_ofAnUnknownTeam_throwsTeamNotFound() {
        // given: criterio 17
        when(teams.findForUpdateById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.renameTeam(99L, "Brigada")).isInstanceOf(TeamNotFoundException.class);
        verifyNoInteractions(events);
    }

    @Test
    void renameTeam_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 19
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.renameTeam(40L, "Brigada")).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(teams, events);
    }

    // --- Baja y reactivación (criterios 6, 7 y 17)

    @Test
    void deactivateTeam_keepsTheMembersAndAuditsIt() {
        // given: criterio 6
        Team team = team(40L, 4L, "Brigada", true);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));

        // when
        Team deactivated = service.deactivateTeam(40L);

        // then: los miembros no se tocan
        assertThat(deactivated.isActive()).isFalse();
        verifyNoInteractions(members);
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("TEAM_DEACTIVATED");
        assertThat(event.resourceId()).isEqualTo(40L);
    }

    @Test
    void deactivateTeam_ofADeactivatedDepartment_isAllowed() {
        // given: criterio 7, darlo de baja se puede siempre
        Team team = team(40L, 4L, "Brigada", true);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThat(service.deactivateTeam(40L).isActive()).isFalse();
    }

    @Test
    void activateTeam_inAnActiveDepartment_keepsTheMembersAndAuditsIt() {
        // given: criterio 6
        Team team = team(40L, 4L, "Brigada", false);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, true)));

        // when
        Team activated = service.activateTeam(40L);

        // then
        assertThat(activated.isActive()).isTrue();
        verifyNoInteractions(members);
        assertThat(published().action()).isEqualTo("TEAM_ACTIVATED");
    }

    @Test
    void deactivateOrActivateTwice_changesNothingAndDoesNotAudit() {
        // given: criterios 6 y 21
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team(40L, 4L, "Brigada", false)));
        when(teams.findForUpdateById(41L)).thenReturn(Optional.of(team(41L, 4L, "Otra", true)));
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, true)));

        // when
        service.deactivateTeam(40L);
        service.activateTeam(41L);

        // then
        verifyNoInteractions(events);
    }

    @Test
    void activateTeam_ofADeactivatedDepartment_throwsInvalidDepartmentWithoutChanges() {
        // given: criterio 7
        Team team = team(40L, 4L, "Brigada", false);
        when(teams.findForUpdateById(40L)).thenReturn(Optional.of(team));
        when(departments.findForUpdateById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThatThrownBy(() -> service.activateTeam(40L)).isInstanceOf(InvalidDepartmentException.class);
        assertThat(team.isActive()).isFalse();
        verifyNoInteractions(events);
    }

    @Test
    void deactivateOrActivate_anUnknownTeam_throwsTeamNotFound() {
        // given: criterio 17
        when(teams.findForUpdateById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.deactivateTeam(99L)).isInstanceOf(TeamNotFoundException.class);
        assertThatThrownBy(() -> service.activateTeam(99L)).isInstanceOf(TeamNotFoundException.class);
        verifyNoInteractions(events);
    }

    @Test
    void deactivateOrActivate_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 19
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.deactivateTeam(40L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.activateTeam(40L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(teams, departments, events);
    }

    // --- Miembros (criterios 8 a 10 y 12)

    @Test
    void setMembers_replacesThemCountingRepeatedIdsOnceAndAuditsTheChange() {
        // given: criterio 8, el equipo tenía al 2 y se piden el 5, el 3 y otra vez el 5
        givenTeam(team(40L, 4L, "Brigada", true), true);
        when(members.findMemberIds(40L)).thenReturn(List.of(2L));
        givenTechnicians(4L, 3L, 5L);

        // when
        service.setMembers(40L, List.of(5L, 3L, 5L));

        // then
        verify(members).deleteByTeamId(40L);
        assertThat(savedMembers()).containsExactly(3L, 5L);
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("TEAM_MEMBERS_CHANGED");
        assertThat(event.resourceId()).isEqualTo(40L);
        assertThat(event.detail()).isEqualTo("Miembros: 2 → 3, 5");
    }

    @Test
    void setMembers_withAnEmptyList_leavesTheTeamWithoutMembers() {
        // given: criterio 8
        givenTeam(team(40L, 4L, "Brigada", true), true);
        when(members.findMemberIds(40L)).thenReturn(List.of(2L, 7L));

        // when
        service.setMembers(40L, List.of());

        // then
        verify(members).deleteByTeamId(40L);
        assertThat(published().detail()).isEqualTo("Miembros: 2, 7 → ninguno");
    }

    @Test
    void setMembers_ofADeactivatedTeam_isAllowed() {
        // given: criterio 8, para dejarlo listo antes de reactivarlo
        givenTeam(team(40L, 4L, "Brigada", false), true);
        when(members.findMemberIds(40L)).thenReturn(List.of());
        givenTechnicians(4L, 3L);

        // when
        service.setMembers(40L, List.of(3L));

        // then
        assertThat(published().detail()).isEqualTo("Miembros: ninguno → 3");
    }

    @Test
    void setMembers_withTheSameMembers_changesNothingAndDoesNotAudit() {
        // given: criterio 21
        givenTeam(team(40L, 4L, "Brigada", true), true);
        when(members.findMemberIds(40L)).thenReturn(List.of(3L, 5L));
        givenTechnicians(4L, 3L, 5L);

        // when
        service.setMembers(40L, List.of(5L, 3L));

        // then
        verify(members, never()).deleteByTeamId(any());
        verify(members, never()).saveAll(any());
        verifyNoInteractions(events);
    }

    @Test
    void setMembers_withAnUnknownUserANonTechnicianOrATechnicianOfAnotherDepartment_throwsWithoutChanges() {
        // given: criterio 9
        givenTeam(team(40L, 4L, "Brigada", true), true);
        givenTechnicians(4L, 3L);
        when(users.findForUpdateById(8L)).thenReturn(Optional.empty());
        when(users.findForUpdateById(9L)).thenReturn(Optional.of(user(9L, Role.OPERATOR)));
        when(memberships.findActiveDepartmentIds(9L, Role.TECHNICIAN)).thenReturn(List.of());
        when(users.findForUpdateById(10L)).thenReturn(Optional.of(user(10L, Role.TECHNICIAN)));
        when(memberships.findActiveDepartmentIds(10L, Role.TECHNICIAN)).thenReturn(List.of(6L));

        // when / then
        for (Long invalid : List.of(8L, 9L, 10L)) {
            assertThatThrownBy(() -> service.setMembers(40L, List.of(3L, invalid)))
                    .isInstanceOf(InvalidTeamMemberException.class);
        }
        verify(members, never()).deleteByTeamId(any());
        verify(members, never()).saveAll(any());
        verifyNoInteractions(events);
    }

    @Test
    void setMembers_ofATeamOfADeactivatedDepartment_throwsInvalidDepartmentBeforeLockingTechnicians() {
        // given: criterio 10
        givenTeam(team(40L, 4L, "Brigada", true), false);

        // when / then
        assertThatThrownBy(() -> service.setMembers(40L, List.of(3L))).isInstanceOf(InvalidDepartmentException.class);
        verifyNoInteractions(users, members, events);
    }

    @Test
    void setMembers_ofAnUnknownTeam_throwsTeamNotFound() {
        // given: criterio 17
        when(teams.findForUpdateById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.setMembers(99L, List.of(3L))).isInstanceOf(TeamNotFoundException.class);
        verifyNoInteractions(users, members, events);
    }

    @Test
    void setMembers_locksTheTeamItsDepartmentAndThenTheTechniciansInIdOrder() {
        // given: criterio 12, el mismo bloqueo que setDepartments
        givenTeam(team(40L, 4L, "Brigada", true), true);
        when(members.findMemberIds(40L)).thenReturn(List.of());
        givenTechnicians(4L, 3L, 5L, 9L);

        // when
        service.setMembers(40L, List.of(9L, 3L, 5L));

        // then
        // and: el departamento también, para que no se dé de baja a la vez (criterio 10)
        InOrder order = Mockito.inOrder(teams, departments, users);
        order.verify(teams).findForUpdateById(40L);
        order.verify(departments).findForUpdateById(4L);
        order.verify(users).findForUpdateById(3L);
        order.verify(users).findForUpdateById(5L);
        order.verify(users).findForUpdateById(9L);
    }

    @Test
    void setMembers_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 19
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.setMembers(40L, List.of(3L))).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(teams, users, members, events);
    }

    private void givenTeam(Team team, boolean departmentActive) {
        when(teams.findForUpdateById(team.getId())).thenReturn(Optional.of(team));
        when(departments.findForUpdateById(team.getDepartmentId()))
                .thenReturn(Optional.of(department(team.getDepartmentId(), departmentActive)));
    }

    private void givenTechnicians(Long departmentId, Long... ids) {
        for (Long id : ids) {
            when(users.findForUpdateById(id)).thenReturn(Optional.of(user(id, Role.TECHNICIAN)));
            when(memberships.findActiveDepartmentIds(id, Role.TECHNICIAN)).thenReturn(List.of(departmentId));
        }
    }

    private static User user(Long id, Role role) {
        User user = User.register("persona" + id + "@ejemplo.es", "hash", "Persona " + id, role, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    @SuppressWarnings("unchecked")
    private List<Long> savedMembers() {
        ArgumentCaptor<List<TeamMember>> captor = ArgumentCaptor.forClass(List.class);
        verify(members).saveAll(captor.capture());
        assertThat(captor.getValue()).allSatisfy(member -> assertThat(member.getId().teamId()).isEqualTo(40L));
        return captor.getValue().stream().map(member -> member.getId().userId()).toList();
    }

    private AuditableAction published() {
        ArgumentCaptor<AuditableAction> captor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(captor.capture());
        return captor.getValue();
    }

    static Team team(Long id, Long departmentId, String name, boolean active) {
        Team team = Team.create(departmentId, name);
        ReflectionTestUtils.setField(team, "id", id);
        if (!active) {
            team.deactivate();
        }
        return team;
    }

    static Department department(Long id, boolean active) {
        Department department = Department.create("Departamento " + id);
        ReflectionTestUtils.setField(department, "id", id);
        if (!active) {
            department.deactivate();
        }
        return department;
    }
}
