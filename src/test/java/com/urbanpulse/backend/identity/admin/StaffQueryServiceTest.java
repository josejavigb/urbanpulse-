package com.urbanpulse.backend.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

/** El listado del personal (spec identity/012) y los departamentos de un técnico y del perfil (spec identity/011). */
class StaffQueryServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final TeamMemberRepository teamMembers = mock(TeamMemberRepository.class);
    private final StaffQueryService service = new StaffQueryService(users, memberships, departments, teamMembers,
            currentUser);

    @Test
    @SuppressWarnings("unchecked")
    void findStaff_readsTheDepartmentsOfTheWholePageInOneQuery() {
        // given: dos técnicos en la página
        User a = user(1L, Role.TECHNICIAN);
        User b = user(2L, Role.TECHNICIAN);
        when(users.findBy(any(Specification.class), any())).thenReturn(List.of(a, b));
        when(memberships.findActiveDepartmentNames(anyCollection(), any())).thenReturn(List.of(
                new UserDepartmentName(1L, 4L, "Movilidad"), new UserDepartmentName(1L, 6L, "Vía pública")));

        // when
        CursorPage<StaffQueryService.StaffView> page = service.findStaff(null, 20, null);

        // then: una sola consulta para toda la página, y quien no tiene ninguno sale con la lista vacía
        verify(memberships, times(1)).findActiveDepartmentNames(List.of(1L, 2L), Role.TECHNICIAN);
        assertThat(page.items()).extracting(view -> view.departments().size()).containsExactly(2, 0);
        verify(currentUser).requireAnyRole(Role.ADMIN);
    }

    @Test
    @SuppressWarnings("unchecked")
    void findStaff_withAnEmptyPage_doesNotQueryDepartments() {
        // given
        when(users.findBy(any(Specification.class), any())).thenReturn(List.of());

        // when
        CursorPage<StaffQueryService.StaffView> page = service.findStaff(null, 20, null);

        // then
        assertThat(page.items()).isEmpty();
        verifyNoInteractions(memberships);
    }

    @Test
    void departmentsOf_aUserWhoIsNotATechnician_isEmptyWithoutQuerying() {
        // when / then: criterio 14
        assertThat(service.departmentsOf(user(3L, Role.OPERATOR))).isEmpty();
        verifyNoInteractions(memberships);
    }

    @Test
    void technicianDepartments_returnsTheActiveOnesOfThatTechnician() {
        // given: criterio 17
        when(users.findById(5L)).thenReturn(Optional.of(user(5L, Role.TECHNICIAN)));
        List<UserDepartmentName> current = List.of(new UserDepartmentName(5L, 4L, "Movilidad"));
        when(memberships.findActiveDepartmentNames(List.of(5L), Role.TECHNICIAN)).thenReturn(current);

        // when / then
        assertThat(service.technicianDepartments(5L)).isEqualTo(current);
        verify(currentUser).requireAnyRole(Role.ADMIN);
    }

    @Test
    void technicianDepartments_ofAnUnknownUserOrNotATechnician_throws() {
        // given: criterio 17, con los errores de los criterios 9 y 11
        when(users.findById(99L)).thenReturn(Optional.empty());
        when(users.findById(3L)).thenReturn(Optional.of(user(3L, Role.OPERATOR)));

        // when / then
        assertThatThrownBy(() -> service.technicianDepartments(99L)).isInstanceOf(UserNotFoundException.class);
        assertThatThrownBy(() -> service.technicianDepartments(3L)).isInstanceOf(UserNotTechnicianException.class);
        verifyNoInteractions(memberships);
    }

    @Test
    void technicianDepartments_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 17, con el 403 del criterio 12
        Mockito.doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.technicianDepartments(5L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(users, memberships);
    }

    @Test
    void findStaff_withTheCitizenRole_isRejectedWithoutReading() {
        // when / then: criterio 10, el listado nunca devuelve ciudadanos
        assertThatThrownBy(() -> service.findStaff(Role.CITIZEN, 20, null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(users, memberships);
    }

    @Test
    void findStaffUser_returnsAStaffAccountWithItsDepartments() {
        // given: criterio 12 de identity/012
        when(users.findById(5L)).thenReturn(Optional.of(user(5L, Role.TECHNICIAN)));
        List<UserDepartmentName> current = List.of(new UserDepartmentName(5L, 4L, "Movilidad"));
        when(memberships.findActiveDepartmentNames(List.of(5L), Role.TECHNICIAN)).thenReturn(current);

        // when
        StaffQueryService.StaffView view = service.findStaffUser(5L);

        // then
        assertThat(view.user().getId()).isEqualTo(5L);
        assertThat(view.departments()).isEqualTo(current);
        verify(currentUser).requireAnyRole(Role.ADMIN);
    }

    @Test
    void findStaffUser_ofACitizenOrAnUnknownUser_throwsUserNotFound() {
        // given: criterio 12, el ADMIN solo consulta personal
        when(users.findById(1L)).thenReturn(Optional.of(user(1L, Role.CITIZEN)));
        when(users.findById(99L)).thenReturn(Optional.empty());

        // when / then
        assertThatThrownBy(() -> service.findStaffUser(1L)).isInstanceOf(UserNotFoundException.class);
        assertThatThrownBy(() -> service.findStaffUser(99L)).isInstanceOf(UserNotFoundException.class);
        verifyNoInteractions(memberships);
    }

    @Test
    void findStaffUser_withoutTheAdminRole_isForbiddenBeforeReadingAnything() {
        // given: criterio 13
        Mockito.doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.findStaffUser(5L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(users, memberships);
    }

    @Test
    void departmentTechnicians_returnsTheTechniciansOfTheDepartmentAsTheRepositoryOrdersThem() {
        // given: spec identity/014, criterio 31. El repositorio los ordena por nombre
        when(departments.existsById(4L)).thenReturn(true);
        List<TechnicianName> technicians = List.of(new TechnicianName(7L, "Ana"), new TechnicianName(3L, "Luis"));
        when(memberships.findTechniciansInActiveDepartment(4L, Role.TECHNICIAN)).thenReturn(technicians);

        // when / then
        assertThat(service.departmentTechnicians(4L)).isEqualTo(technicians);
        verify(currentUser).requireAnyRole(Role.OPERATOR, Role.ADMIN);
    }

    @Test
    void departmentTechnicians_ofADeactivatedDepartment_isEmpty() {
        // given: criterio 32, la consulta solo cuenta departamentos activos
        when(departments.existsById(5L)).thenReturn(true);
        when(memberships.findTechniciansInActiveDepartment(5L, Role.TECHNICIAN)).thenReturn(List.of());

        // when / then
        assertThat(service.departmentTechnicians(5L)).isEmpty();
    }

    @Test
    void departmentTechnicians_ofAnUnknownDepartment_throwsDepartmentNotFound() {
        // given: criterio 33
        when(departments.existsById(99L)).thenReturn(false);

        // when / then
        assertThatThrownBy(() -> service.departmentTechnicians(99L)).isInstanceOf(DepartmentNotFoundException.class);
        verifyNoInteractions(memberships);
    }

    @Test
    void departmentTechnicians_withoutTheRole_isForbiddenBeforeReadingTheDepartment() {
        // given: criterio 34, un 403 nunca revela si el departamento existe
        Mockito.doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.OPERATOR, Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.departmentTechnicians(4L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(departments, memberships);
    }

    @Test
    void teamIdsOf_aUserWhoIsNotATechnician_isEmptyWithoutQuerying() {
        // when / then: spec identity/014, criterio 40
        for (Role role : List.of(Role.OPERATOR, Role.CITIZEN, Role.ADMIN, Role.AUDITOR)) {
            assertThat(service.teamIdsOf(user(3L, role))).isEmpty();
        }
        verifyNoInteractions(teamMembers);
    }

    @Test
    void teamIdsOf_aTechnician_returnsTheResultOfASingleQuery() {
        // given: criterios 39 y 42
        when(teamMembers.findActiveTeamIdsOf(5L, Role.TECHNICIAN)).thenReturn(List.of(10L, 12L));

        // when / then
        assertThat(service.teamIdsOf(user(5L, Role.TECHNICIAN))).containsExactly(10L, 12L);
        verify(teamMembers, times(1)).findActiveTeamIdsOf(5L, Role.TECHNICIAN);
    }

    private static User user(long id, Role role) {
        User user = User.register("persona" + id + "@ejemplo.es", "hash", "Persona " + id, role, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
