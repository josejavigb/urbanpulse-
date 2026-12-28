package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * Un fallo de la base de datos llega al llamante: nunca se devuelve un conjunto vacío por un error (spec
 * identity/011, criterio 6, e identity/014, criterio 30). Así ningún consumidor confunde un fallo con "sin
 * departamentos" o "equipo sin miembros".
 */
class DatabaseUserDirectoryTest {

    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final TeamRepository teams = mock(TeamRepository.class);
    private final TeamMemberRepository teamMembers = mock(TeamMemberRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DatabaseUserDirectory directory =
            new DatabaseUserDirectory(users, memberships, teams, teamMembers);

    @Test
    void roleOf_whenTheQueryFails_propagatesTheException() {
        // given: spec shared/004, criterio 18
        when(users.findById(anyLong())).thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.roleOf(1L)).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void nameOf_whenTheQueryFails_propagatesTheException() {
        // given: spec shared/005, criterio 9
        when(users.findById(anyLong())).thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.nameOf(1L)).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void departmentIdsOf_whenTheQueryFails_propagatesTheException() {
        // given
        when(memberships.findActiveDepartmentIds(anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.departmentIdsOf(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void departmentOfTeam_whenTheQueryFails_propagatesTheException() {
        // given
        when(teams.findActiveDepartmentIdOf(anyLong()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.departmentOfTeam(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void teamNameOf_whenTheQueryFails_propagatesTheException() {
        // given: spec lifecycle/023
        when(teams.findById(anyLong())).thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.teamNameOf(1L)).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void memberIdsOf_whenTheQueryFails_propagatesTheException() {
        // given
        when(teamMembers.findActiveMemberIds(anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.memberIdsOf(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void technicianIdsIn_whenTheQueryFails_propagatesTheException() {
        // given
        when(memberships.findUserIdsInActiveDepartment(anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.technicianIdsIn(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
