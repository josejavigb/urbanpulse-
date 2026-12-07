package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.admin.StaffQueryService.StaffView;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * El ADMIN da de alta cuentas de personal (spec identity/012, criterios 1 a 9): operadores, técnicos y auditores (spec
 * identity/013), los técnicos con sus departamentos. La cuenta, sus departamentos y la auditoría se guardan en una sola transacción, así que un error no
 * deja nada a medias. A diferencia del registro, BCrypt se calcula dentro de ella: es un alta poco frecuente del ADMIN.
 */
@Service
public class StaffAccountService {

    /** Los roles que el ADMIN puede dar en el alta. El controlador los valida antes (422 VALIDATION_ERROR). */
    private static final Set<Role> CREATABLE_ROLES = Set.of(Role.OPERATOR, Role.TECHNICIAN, Role.AUDITOR);

    private final AuthService authService;
    private final ActiveDepartments activeDepartments;
    private final UserDepartmentRepository memberships;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher events;

    StaffAccountService(AuthService authService, ActiveDepartments activeDepartments,
                        UserDepartmentRepository memberships, CurrentUserService currentUserService,
                        ApplicationEventPublisher events) {
        this.authService = authService;
        this.activeDepartments = activeDepartments;
        this.memberships = memberships;
        this.currentUserService = currentUserService;
        this.events = events;
    }

    /**
     * Crea la cuenta y devuelve la cuenta con sus departamentos activos, ordenados por nombre.
     *
     * @throws UserNotTechnicianException si llegan departamentos para quien no es técnico
     * @throws com.urbanpulse.backend.identity.InvalidDepartmentException si alguno no existe o está dado de baja
     * @throws com.urbanpulse.backend.identity.auth.EmailAlreadyRegisteredException si el correo ya tiene cuenta
     */
    @Transactional
    public StaffView createStaffUser(String fullName, String email, String password, Role role,
                                     Collection<Long> departmentIds) {
        currentUserService.requireAnyRole(Role.ADMIN);
        if (!CREATABLE_ROLES.contains(role)) {
            throw new IllegalArgumentException("Solo se pueden crear cuentas de OPERATOR, TECHNICIAN o AUDITOR: " + role);
        }
        if (role != Role.TECHNICIAN && departmentIds != null && !departmentIds.isEmpty()) {
            throw new UserNotTechnicianException();
        }
        Set<Long> departments = activeDepartments.require(departmentIds);

        User user = authService.createAccount(email, password, fullName, role);
        memberships.saveAll(departments.stream().map(id -> UserDepartment.of(user.getId(), id)).toList());
        // Sin el correo ni la contraseña en el detalle: solo el rol y los ids de los departamentos (criterio 4)
        events.publishEvent(AuditableAction.of(currentUserService.currentUserId(), "USER_CREATED", "USER",
                user.getId(), "Rol: " + role + "; departamentos: " + ActiveDepartments.describe(departments),
                Instant.now()));
        List<UserDepartmentName> names = departments.isEmpty() ? List.of()
                : memberships.findActiveDepartmentNames(List.of(user.getId()), Role.TECHNICIAN);
        return new StaffView(user, names);
    }
}
