package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * El ADMIN fija los departamentos de un técnico (spec identity/011, criterios 7 a 12). La lista sustituye a la
 * anterior y el cambio se audita, solo si cambia algo (spec identity/008).
 */
@Service
public class TechnicianDepartmentService {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final UserDepartmentRepository memberships;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher events;

    TechnicianDepartmentService(UserRepository userRepository, DepartmentRepository departmentRepository,
                                UserDepartmentRepository memberships, CurrentUserService currentUserService,
                                ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.memberships = memberships;
        this.currentUserService = currentUserService;
        this.events = events;
    }

    /**
     * Sustituye los departamentos activos del técnico y devuelve los que tiene después, ordenados por nombre. Los ids
     * repetidos cuentan una sola vez. Las pertenencias a departamentos dados de baja no se tocan: vuelven a contar si
     * el departamento se reactiva (Q-3).
     */
    @Transactional
    public List<UserDepartmentName> setDepartments(Long userId, Collection<Long> departmentIds) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        User user = userRepository.findForUpdateById(userId).orElseThrow(UserNotFoundException::new);
        if (user.getRole() != Role.TECHNICIAN) {
            throw new UserNotTechnicianException();
        }
        Set<Long> requested = new TreeSet<>(departmentIds);
        List<Department> found = departmentRepository.findAllById(requested);
        if (found.size() != requested.size() || !found.stream().allMatch(Department::isActive)) {
            throw new InvalidDepartmentException();
        }

        Set<Long> before = new TreeSet<>(memberships.findActiveDepartmentIds(userId, Role.TECHNICIAN));
        if (!before.equals(requested)) {
            List<Long> removed = before.stream().filter(id -> !requested.contains(id)).toList();
            if (!removed.isEmpty()) {
                memberships.deleteMemberships(userId, removed);
            }
            memberships.saveAll(requested.stream().filter(id -> !before.contains(id))
                    .map(id -> UserDepartment.of(userId, id)).toList());
            events.publishEvent(AuditableAction.of(actorId, "USER_DEPARTMENTS_CHANGED", "USER", userId,
                    "Departamentos: " + describe(before) + " → " + describe(requested), Instant.now()));
        }
        return memberships.findActiveDepartmentNames(List.of(userId), Role.TECHNICIAN);
    }

    private static String describe(Set<Long> departmentIds) {
        return departmentIds.isEmpty() ? "ninguno"
                : departmentIds.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }
}
