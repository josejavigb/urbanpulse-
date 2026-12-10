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
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.TeamNameTakenException;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
        when(teams.findById(40L)).thenReturn(Optional.of(team));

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
        when(teams.findById(40L)).thenReturn(Optional.of(team));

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
        when(teams.findById(40L)).thenReturn(Optional.of(team));
        when(teams.existsByDepartmentIdAndNameIgnoreCaseAndIdNot(4L, "BRIGADA 2", 40L)).thenReturn(true);

        // when / then
        assertThatThrownBy(() -> service.renameTeam(40L, "BRIGADA 2")).isInstanceOf(TeamNameTakenException.class);
        verify(teams, never()).saveAndFlush(any());
        verifyNoInteractions(events);
    }

    @Test
    void renameTeam_ofAnUnknownTeam_throwsTeamNotFound() {
        // given: criterio 17
        when(teams.findById(99L)).thenReturn(Optional.empty());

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
        when(teams.findById(40L)).thenReturn(Optional.of(team));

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
        when(teams.findById(40L)).thenReturn(Optional.of(team));
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThat(service.deactivateTeam(40L).isActive()).isFalse();
    }

    @Test
    void activateTeam_inAnActiveDepartment_keepsTheMembersAndAuditsIt() {
        // given: criterio 6
        Team team = team(40L, 4L, "Brigada", false);
        when(teams.findById(40L)).thenReturn(Optional.of(team));
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, true)));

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
        when(teams.findById(40L)).thenReturn(Optional.of(team(40L, 4L, "Brigada", false)));
        when(teams.findById(41L)).thenReturn(Optional.of(team(41L, 4L, "Otra", true)));
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, true)));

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
        when(teams.findById(40L)).thenReturn(Optional.of(team));
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThatThrownBy(() -> service.activateTeam(40L)).isInstanceOf(InvalidDepartmentException.class);
        assertThat(team.isActive()).isFalse();
        verifyNoInteractions(events);
    }

    @Test
    void deactivateOrActivate_anUnknownTeam_throwsTeamNotFound() {
        // given: criterio 17
        when(teams.findById(99L)).thenReturn(Optional.empty());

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
