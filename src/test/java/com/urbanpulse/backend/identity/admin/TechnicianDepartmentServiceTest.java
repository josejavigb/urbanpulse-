package com.urbanpulse.backend.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Fijar los departamentos de un técnico (spec identity/011, criterios 7 a 12), que lo saca de los equipos de los
 * departamentos que pierde (spec identity/014, criterios 22, 23 y 25).
 */
class TechnicianDepartmentServiceTest {

    private static final long ADMIN_ID = 1L;
    private static final long TECHNICIAN_ID = 5L;

    private final UserRepository users = mock(UserRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TeamMemberRepository teamMembers = mock(TeamMemberRepository.class);
    private final TechnicianDepartmentService service = new TechnicianDepartmentService(users,
            new ActiveDepartments(departments), memberships, teamMembers, currentUser, events);

    @BeforeEach
    void givenAnAdminAndATechnician() {
        when(currentUser.currentUserId()).thenReturn(ADMIN_ID);
        when(users.findForUpdateById(TECHNICIAN_ID)).thenReturn(Optional.of(user(TECHNICIAN_ID, Role.TECHNICIAN)));
    }

    @Test
    void setDepartments_replacesThemAndAuditsTheChange() {
        // given: tenía el 1 y pasa a tener el 2 y el 3 (criterios 7 y 8)
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true), department(3L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(1L));
        List<UserDepartmentName> after = List.of(new UserDepartmentName(TECHNICIAN_ID, 2L, "Alumbrado público"));
        when(memberships.findActiveDepartmentNames(List.of(TECHNICIAN_ID), Role.TECHNICIAN)).thenReturn(after);

        // when
        List<UserDepartmentName> result = service.setDepartments(TECHNICIAN_ID, List.of(3L, 2L));

        // then
        assertThat(result).isEqualTo(after);
        verify(memberships).deleteMemberships(TECHNICIAN_ID, List.of(1L));
        verify(memberships).saveAll(memberships(2L, 3L));
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        assertThat(audited.getValue().action()).isEqualTo("USER_DEPARTMENTS_CHANGED");
        assertThat(audited.getValue().resourceType()).isEqualTo("USER");
        assertThat(audited.getValue().resourceId()).isEqualTo(TECHNICIAN_ID);
        assertThat(audited.getValue().actorId()).isEqualTo(ADMIN_ID);
        assertThat(audited.getValue().detail()).isEqualTo("Departamentos: 1 → 2, 3");
    }

    @Test
    void setDepartments_removingADepartmentWithTeams_takesTheTechnicianOutOfThemAndSaysSoInTheAudit() {
        // given: spec identity/014, criterios 22 y 23. Tenía el 1 y el 2, se queda con el 2; en el 1 era de los equipos 10 y 11
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(1L, 2L));
        when(teamMembers.findTeamIdsOfUserInDepartments(TECHNICIAN_ID, List.of(1L))).thenReturn(List.of(10L, 11L));

        // when
        service.setDepartments(TECHNICIAN_ID, List.of(2L));

        // then
        verify(teamMembers).deleteFromTeamsOfDepartments(TECHNICIAN_ID, List.of(1L));
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        assertThat(audited.getValue().detail()).isEqualTo("Departamentos: 1, 2 → 2. Sale de los equipos: 10, 11");
    }

    @Test
    void setDepartments_removingADepartmentWithoutTeamsOfHis_keepsTheUsualDetail() {
        // given: criterio 25
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(1L, 2L));
        when(teamMembers.findTeamIdsOfUserInDepartments(TECHNICIAN_ID, List.of(1L))).thenReturn(List.of());

        // when
        service.setDepartments(TECHNICIAN_ID, List.of(2L));

        // then
        verify(teamMembers, never()).deleteFromTeamsOfDepartments(any(), any());
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        assertThat(audited.getValue().detail()).isEqualTo("Departamentos: 1, 2 → 2");
    }

    @Test
    void setDepartments_onlyAddingDepartments_doesNotTouchTheTeams() {
        // given: criterio 25
        when(departments.findAllById(any())).thenReturn(List.of(department(1L, true), department(2L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(1L));

        // when
        service.setDepartments(TECHNICIAN_ID, List.of(1L, 2L));

        // then
        verifyNoInteractions(teamMembers);
    }

    @Test
    void setDepartments_withAnEmptyList_removesThemAll() {
        // given: criterio 7, una lista vacía le quita todos
        when(departments.findAllById(any())).thenReturn(List.of());
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(4L));

        // when
        service.setDepartments(TECHNICIAN_ID, List.of());

        // then
        verify(memberships).deleteMemberships(TECHNICIAN_ID, List.of(4L));
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        assertThat(audited.getValue().detail()).isEqualTo("Departamentos: 4 → ninguno");
    }

    @Test
    void setDepartments_withTheSameListAndRepeatedIds_changesAndAuditsNothing() {
        // given: criterios 8 y 10, ya tenía el 2 y el 3, y se envían repetidos
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true), department(3L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(2L, 3L));

        // when
        service.setDepartments(TECHNICIAN_ID, List.of(3L, 2L, 3L));

        // then
        verify(memberships, never()).deleteMemberships(any(), anyCollection());
        verify(memberships, never()).saveAll(anyCollection());
        verifyNoInteractions(events);
    }

    @Test
    void setDepartments_keepingSomeActiveOnes_onlyRemovesAndAddsTheDifference() {
        // given: tenía el 1 y el 2 activos (y quizá otros inactivos, que la consulta no devuelve) y pasa al 2 y el 3
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true), department(3L, true)));
        when(memberships.findActiveDepartmentIds(TECHNICIAN_ID, Role.TECHNICIAN)).thenReturn(List.of(1L, 2L));

        // when
        service.setDepartments(TECHNICIAN_ID, List.of(2L, 3L));

        // then
        verify(memberships).deleteMemberships(TECHNICIAN_ID, List.of(1L));
        verify(memberships).saveAll(memberships(3L));
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        assertThat(audited.getValue().detail()).isEqualTo("Departamentos: 1, 2 → 2, 3");
    }

    @Test
    void setDepartments_withAnInactiveOrUnknownDepartment_throwsInvalidDepartment() {
        // given: criterio 10. El 9 no existe y el 2 está dado de baja
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, false)));

        // when / then
        assertThatThrownBy(() -> service.setDepartments(TECHNICIAN_ID, List.of(2L)))
                .isInstanceOf(InvalidDepartmentException.class);
        Mockito.reset(departments);
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true)));
        assertThatThrownBy(() -> service.setDepartments(TECHNICIAN_ID, List.of(2L, 9L)))
                .isInstanceOf(InvalidDepartmentException.class);
        verify(memberships, never()).deleteMemberships(any(), anyCollection());
        verifyNoInteractions(events);
    }

    @Test
    void setDepartments_ofAUserWhoIsNotATechnician_throwsUserNotTechnician() {
        // given: criterio 9
        when(users.findForUpdateById(2L)).thenReturn(Optional.of(user(2L, Role.OPERATOR)));

        // when / then
        assertThatThrownBy(() -> service.setDepartments(2L, List.of(1L)))
                .isInstanceOf(UserNotTechnicianException.class);
        verifyNoInteractions(memberships, events);
    }

    @Test
    void setDepartments_ofAnUnknownUser_throwsUserNotFound() {
        // given: criterio 11
        when(users.findForUpdateById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.setDepartments(99L, List.of(1L)))
                .isInstanceOf(UserNotFoundException.class);
        verifyNoInteractions(memberships, events);
    }

    @Test
    void setDepartments_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 12
        Mockito.doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.setDepartments(TECHNICIAN_ID, List.of(1L)))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(memberships, events);
        verify(users, never()).findForUpdateById(any());
    }

    private static User user(long id, Role role) {
        User user = User.register("persona" + id + "@ejemplo.es", "hash", "Persona " + id, role, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static Department department(long id, boolean active) {
        Department department = Department.create("Departamento " + id);
        ReflectionTestUtils.setField(department, "id", id);
        if (!active) {
            department.deactivate();
        }
        return department;
    }

    /** Las pertenencias nuevas del técnico que se guardan, por id de departamento y en orden. */
    private static Iterable<UserDepartment> memberships(Long... departmentIds) {
        return argThat(saved -> saved != null && StreamSupport.stream(saved.spliterator(), false)
                .map(membership -> membership.getId())
                .allMatch(id -> id.userId().equals(TECHNICIAN_ID))
                && StreamSupport.stream(saved.spliterator(), false)
                .map(membership -> membership.getId().departmentId()).toList().equals(List.of(departmentIds)));
    }
}
