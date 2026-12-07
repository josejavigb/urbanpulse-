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
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.auth.EmailAlreadyRegisteredException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.time.Instant;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/** Alta de cuentas de personal (spec identity/012, criterios 1, 2, 4, 7, 8 y 9). */
class StaffAccountServiceTest {

    private static final long ADMIN_ID = 1L;
    private static final long NEW_ID = 50L;
    private static final String PASSWORD = "contrasena-inicial";

    private final AuthService authService = mock(AuthService.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final StaffAccountService service = new StaffAccountService(authService,
            new ActiveDepartments(departments), memberships, currentUser, events);

    @BeforeEach
    void givenAnAdmin() {
        when(currentUser.currentUserId()).thenReturn(ADMIN_ID);
    }

    @Test
    void createStaffUser_asOperator_createsTheAccountAndAuditsIt() {
        // given: criterios 1 y 4
        when(authService.createAccount("op@ejemplo.es", PASSWORD, "Operadora", Role.OPERATOR))
                .thenReturn(user(Role.OPERATOR));

        // when
        StaffQueryService.StaffView created =
                service.createStaffUser("Operadora", "op@ejemplo.es", PASSWORD, Role.OPERATOR, null);

        // then: sin departamentos, y la auditoría sin el correo ni la contraseña
        assertThat(created.user().getId()).isEqualTo(NEW_ID);
        assertThat(created.departments()).isEmpty();
        AuditableAction audited = audited();
        assertThat(audited.action()).isEqualTo("USER_CREATED");
        assertThat(audited.resourceType()).isEqualTo("USER");
        assertThat(audited.resourceId()).isEqualTo(NEW_ID);
        assertThat(audited.actorId()).isEqualTo(ADMIN_ID);
        assertThat(audited.detail()).isEqualTo("Rol: OPERATOR; departamentos: ninguno")
                .doesNotContain("op@ejemplo.es").doesNotContain(PASSWORD);
    }

    @Test
    void createStaffUser_asTechnicianWithRepeatedDepartments_savesEachOnceAndReturnsTheirNames() {
        // given: criterio 2 y el id repetido del criterio 7
        when(departments.findAllById(any())).thenReturn(List.of(department(2L, true), department(4L, true)));
        when(authService.createAccount(any(), any(), any(), any())).thenReturn(user(Role.TECHNICIAN));
        List<UserDepartmentName> names = List.of(new UserDepartmentName(NEW_ID, 2L, "Alumbrado público"),
                new UserDepartmentName(NEW_ID, 4L, "Movilidad"));
        when(memberships.findActiveDepartmentNames(List.of(NEW_ID), Role.TECHNICIAN)).thenReturn(names);

        // when
        StaffQueryService.StaffView created =
                service.createStaffUser("Técnico", "tec@ejemplo.es", PASSWORD, Role.TECHNICIAN, List.of(4L, 2L, 4L));

        // then
        assertThat(created.departments()).isEqualTo(names);
        verify(memberships).saveAll(argThat((Iterable<UserDepartment> saved) -> StreamSupport
                .stream(saved.spliterator(), false).map(membership -> membership.getId().departmentId()).toList()
                .equals(List.of(2L, 4L))));
        assertThat(audited().detail()).isEqualTo("Rol: TECHNICIAN; departamentos: 2, 4");
    }

    @Test
    void createStaffUser_asTechnicianWithoutDepartments_createsItWithNone() {
        // given: criterio 2, con la lista vacía
        when(authService.createAccount(any(), any(), any(), any())).thenReturn(user(Role.TECHNICIAN));

        // when
        StaffQueryService.StaffView created =
                service.createStaffUser("Técnico", "tec@ejemplo.es", PASSWORD, Role.TECHNICIAN, List.of());

        // then
        assertThat(created.departments()).isEmpty();
        verifyNoInteractions(departments);
        assertThat(audited().detail()).isEqualTo("Rol: TECHNICIAN; departamentos: ninguno");
    }

    @Test
    void createStaffUser_withAnInactiveOrUnknownDepartment_createsNothing() {
        // given: criterio 7. El 9 no existe y el 3 está dado de baja
        when(departments.findAllById(any())).thenReturn(List.of(department(3L, false)));

        // when / then
        assertThatThrownBy(() -> service.createStaffUser("Técnico", "tec@ejemplo.es", PASSWORD, Role.TECHNICIAN,
                List.of(3L, 9L))).isInstanceOf(InvalidDepartmentException.class);
        verifyNoInteractions(authService, events);
        verify(memberships, never()).saveAll(anyCollection());
    }

    @Test
    void createStaffUser_asOperatorWithDepartments_throwsUserNotTechnician() {
        // when / then: criterio 8
        assertThatThrownBy(() -> service.createStaffUser("Operadora", "op@ejemplo.es", PASSWORD, Role.OPERATOR,
                List.of(1L))).isInstanceOf(UserNotTechnicianException.class);
        verifyNoInteractions(authService, departments, memberships, events);
    }

    @Test
    void createStaffUser_withAnEmailInUse_letsTheConflictThroughWithoutAuditing() {
        // given: criterio 5, AuthService traduce el índice único
        when(authService.createAccount(any(), any(), any(), any())).thenThrow(new EmailAlreadyRegisteredException());

        // when / then
        assertThatThrownBy(() -> service.createStaffUser("Operadora", "op@ejemplo.es", PASSWORD, Role.OPERATOR,
                null)).isInstanceOf(EmailAlreadyRegisteredException.class);
        verifyNoInteractions(events);
    }

    @Test
    void createStaffUser_withARoleThatCannotBeCreated_isRejected() {
        // when / then: el controlador ya los rechaza con 422; el servicio tampoco los crea
        for (Role role : List.of(Role.ADMIN, Role.CITIZEN)) {
            assertThatThrownBy(() -> service.createStaffUser("Persona", "p@ejemplo.es", PASSWORD, role, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(authService, events);
    }

    @Test
    void createStaffUser_withoutTheAdminRole_isForbiddenBeforeWritingAnything() {
        // given: criterio 9
        Mockito.doThrow(new ForbiddenException()).when(currentUser).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.createStaffUser("Operadora", "op@ejemplo.es", PASSWORD, Role.OPERATOR,
                null)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(authService, departments, memberships, events);
    }

    private AuditableAction audited() {
        ArgumentCaptor<AuditableAction> audited = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(audited.capture());
        return audited.getValue();
    }

    private static User user(Role role) {
        User user = User.register("nuevo@ejemplo.es", "hash", "Persona nueva", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", NEW_ID);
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
}
