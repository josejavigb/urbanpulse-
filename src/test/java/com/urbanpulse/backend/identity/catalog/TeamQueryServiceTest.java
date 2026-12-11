package com.urbanpulse.backend.identity.catalog;

import static com.urbanpulse.backend.identity.catalog.TeamAdminServiceTest.department;
import static com.urbanpulse.backend.identity.catalog.TeamAdminServiceTest.team;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.TeamMemberName;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Consulta de equipos (spec identity/014, criterios 13 a 16 y 18). Leer no publica nada: no recibe el publicador. */
class TeamQueryServiceTest {

    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final TeamQueryService service = new TeamQueryService(teams, members, departments, currentUser);

    @Test
    void departmentTeams_readsTheMembersOfAllTheTeamsInOneCallAndGivesEachOnlyItsOwn() {
        // given: criterio 13, tres equipos en el orden del repositorio (por nombre)
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, true)));
        when(teams.findAllByDepartmentIdAndActiveTrueOrderByNameAscIdAsc(4L)).thenReturn(List.of(
                team(10L, 4L, "Alfa", true), team(11L, 4L, "Beta", true), team(12L, 4L, "Gamma", true)));
        when(members.findMemberNames(List.of(10L, 11L, 12L))).thenReturn(List.of(
                new TeamMemberName(10L, 7L, "Ana"), new TeamMemberName(10L, 3L, "Luis"),
                new TeamMemberName(12L, 7L, "Ana")));

        // when
        List<TeamView> found = service.departmentTeams(4L, false);

        // then
        verify(members, times(1)).findMemberNames(List.of(10L, 11L, 12L));
        verify(currentUser).requireAnyRole(Role.OPERATOR, Role.ADMIN);
        assertThat(found).extracting(view -> view.team().getName()).containsExactly("Alfa", "Beta", "Gamma");
        assertThat(found.get(0).members()).containsExactly(new TechnicianName(7L, "Ana"), new TechnicianName(3L, "Luis"));
        assertThat(found.get(1).members()).isEmpty();
        assertThat(found.get(2).members()).containsExactly(new TechnicianName(7L, "Ana"));
    }

    @Test
    void departmentTeams_withoutTeams_doesNotQueryMembers() {
        // given
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, true)));
        when(teams.findAllByDepartmentIdAndActiveTrueOrderByNameAscIdAsc(4L)).thenReturn(List.of());

        // when / then
        assertThat(service.departmentTeams(4L, false)).isEmpty();
        verifyNoInteractions(members);
    }

    @Test
    void departmentTeams_ofADeactivatedDepartmentWithoutIncludeInactive_isEmpty() {
        // given: criterio 14
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, false)));

        // when / then
        assertThat(service.departmentTeams(4L, false)).isEmpty();
        verifyNoInteractions(teams, members);
    }

    @Test
    void departmentTeams_withIncludeInactive_returnsAllTheTeamsEvenOfADeactivatedDepartment() {
        // given: criterio 15
        when(departments.findById(4L)).thenReturn(Optional.of(department(4L, false)));
        when(teams.findAllByDepartmentIdOrderByNameAscIdAsc(4L)).thenReturn(List.of(team(10L, 4L, "Alfa", false)));
        when(members.findMemberNames(List.of(10L))).thenReturn(List.of());

        // when
        List<TeamView> found = service.departmentTeams(4L, true);

        // then
        assertThat(found).extracting(view -> view.team().isActive()).containsExactly(false);
        verify(currentUser).requireAnyRole(Role.ADMIN);
    }

    @Test
    void departmentTeams_withIncludeInactiveAndWithoutAdmin_isForbiddenBeforeReading() {
        // given: criterio 15, un OPERATOR
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.departmentTeams(4L, true)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(departments, teams, members);
    }

    @Test
    void departmentTeams_withoutTheRole_isForbiddenBeforeReadingTheDepartment() {
        // given: criterio 19
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.OPERATOR, Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.departmentTeams(4L, false)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(departments, teams, members);
    }

    @Test
    void departmentTeams_ofAnUnknownDepartment_throwsDepartmentNotFound() {
        // given: criterio 14
        when(departments.findById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.departmentTeams(99L, false))
                .isInstanceOf(DepartmentNotFoundException.class);
    }

    @Test
    void team_returnsAnActiveOrDeactivatedTeamWithItsMembers() {
        // given: criterio 16
        when(teams.findById(10L)).thenReturn(Optional.of(team(10L, 4L, "Alfa", false)));
        when(members.findMemberNames(List.of(10L))).thenReturn(List.of(new TeamMemberName(10L, 7L, "Ana")));

        // when
        TeamView view = service.team(10L);

        // then
        verify(currentUser).requireAnyRole(Role.ADMIN);
        assertThat(view.team().isActive()).isFalse();
        assertThat(view.members()).containsExactly(new TechnicianName(7L, "Ana"));
    }

    @Test
    void team_unknownOrWithoutAdmin_throws() {
        // given: criterios 16 y 19
        when(teams.findById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.team(99L)).isInstanceOf(TeamNotFoundException.class);
        doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);
        assertThatThrownBy(() -> service.team(10L)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void withMembers_addsTheMembersOfThatTeam() {
        // given: lo usa la respuesta de cada acción del ADMIN, que ya ha comprobado el rol
        when(members.findMemberNames(List.of(10L))).thenReturn(List.of(new TeamMemberName(10L, 3L, "Luis")));

        // when / then
        assertThat(service.withMembers(team(10L, 4L, "Alfa", true)).members())
                .containsExactly(new TechnicianName(3L, "Luis"));
        verifyNoInteractions(currentUser);
    }
}
