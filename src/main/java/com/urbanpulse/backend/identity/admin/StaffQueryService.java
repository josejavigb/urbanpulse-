package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Las cuentas de personal con sus departamentos, para el ADMIN (spec identity/012, criterios 10 a 12), los
 * departamentos de un técnico (spec identity/011, criterio 17), los de un usuario para su perfil (criterio 14) y los
 * técnicos de un departamento (spec identity/014, decisión 9).
 */
@Service
public class StaffQueryService {

    /** Los roles del personal, también el auditor (spec identity/013): el listado nunca devuelve ciudadanos (spec identity/012, criterio 10). */
    public static final Set<Role> STAFF_ROLES = EnumSet.of(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN, Role.AUDITOR);

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository userRepository;
    private final UserDepartmentRepository memberships;
    private final DepartmentRepository departmentRepository;
    private final TeamMemberRepository teamMembers;
    private final CurrentUserService currentUserService;

    StaffQueryService(UserRepository userRepository, UserDepartmentRepository memberships,
                      DepartmentRepository departmentRepository, TeamMemberRepository teamMembers,
                      CurrentUserService currentUserService) {
        this.userRepository = userRepository;
        this.memberships = memberships;
        this.departmentRepository = departmentRepository;
        this.teamMembers = teamMembers;
        this.currentUserService = currentUserService;
    }

    /** Una cuenta de personal, con sus departamentos activos ordenados por nombre (vacíos si no es técnico). */
    public record StaffView(User user, List<UserDepartmentName> departments) {
    }

    /**
     * Las cuentas de personal, de la más reciente a la más antigua, paginadas por cursor como la auditoría. Sin rol,
     * las de OPERATOR, TECHNICIAN y ADMIN; con rol, solo las de ese. Los departamentos de toda la página se leen en
     * una sola consulta. El controlador valida el rol y pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<StaffView> findStaff(Role role, int pageSize, String pageToken) {
        currentUserService.requireAnyRole(Role.ADMIN);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);

        if (role != null && !STAFF_ROLES.contains(role)) {
            throw new IllegalArgumentException("Solo se listan cuentas de personal: " + role);
        }
        List<Specification<User>> filters = new ArrayList<>();
        filters.add(role == null
                ? (root, query, cb) -> root.get("role").in(STAFF_ROLES)
                : (root, query, cb) -> cb.equal(root.get("role"), role));
        if (cursor != null) {
            filters.add((root, query, cb) -> cb.or(cb.lessThan(root.get("createdAt"), cursor.createdAt()),
                    cb.and(cb.equal(root.get("createdAt"), cursor.createdAt()),
                            cb.lessThan(root.get("id"), cursor.id()))));
        }
        List<User> fetched = userRepository.findBy(Specification.allOf(filters),
                query -> query.sortBy(NEWEST_FIRST).limit(pageSize + 1).all());
        CursorPage<User> page = CursorPage.of(fetched, pageSize,
                user -> new PageCursor(user.getCreatedAt(), user.getId()), Function.identity());

        Map<Long, List<UserDepartmentName>> departments = departmentsOf(page.items().stream().map(User::getId).toList());
        return new CursorPage<>(page.items().stream()
                .map(user -> new StaffView(user, departments.getOrDefault(user.getId(), List.of())))
                .toList(), page.nextPageToken());
    }

    /**
     * Una cuenta de personal con sus departamentos activos (spec identity/012, criterio 12). Un ciudadano o un id que
     * no existe dan USER_NOT_FOUND: el ADMIN solo consulta personal.
     */
    @Transactional(readOnly = true)
    public StaffView findStaffUser(Long userId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        User user = userRepository.findById(userId)
                .filter(candidate -> STAFF_ROLES.contains(candidate.getRole()))
                .orElseThrow(UserNotFoundException::new);
        return new StaffView(user, departmentsOf(user));
    }

    /**
     * Los departamentos activos de un técnico en este momento, ordenados por nombre: la pantalla del ADMIN parte de
     * ellos al abrir el formulario, no de la fila que cargó antes (criterio 17).
     */
    @Transactional(readOnly = true)
    public List<UserDepartmentName> technicianDepartments(Long userId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        User user = userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
        if (user.getRole() != Role.TECHNICIAN) {
            throw new UserNotTechnicianException();
        }
        return memberships.findActiveDepartmentNames(List.of(userId), Role.TECHNICIAN);
    }

    /**
     * Los técnicos de un departamento, por nombre, para OPERATOR y ADMIN (spec identity/014, criterios 31 a 34). El rol
     * va antes que el departamento, para que un 403 no revele si existe. De un departamento de baja, lista vacía.
     */
    @Transactional(readOnly = true)
    public List<TechnicianName> departmentTechnicians(Long departmentId) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.ADMIN);
        if (!departmentRepository.existsById(departmentId)) {
            throw new DepartmentNotFoundException();
        }
        return memberships.findTechniciansInActiveDepartment(departmentId, Role.TECHNICIAN);
    }

    /** Los departamentos activos del usuario, ordenados por nombre. Vacío si no es técnico, sin consultar. */
    @Transactional(readOnly = true)
    public List<UserDepartmentName> departmentsOf(User user) {
        if (user.getRole() != Role.TECHNICIAN) {
            return List.of();
        }
        return memberships.findActiveDepartmentNames(List.of(user.getId()), Role.TECHNICIAN);
    }

    /**
     * Los ids de los equipos activos del usuario, ordenados, con la misma regla que la fachada (spec identity/014,
     * decisión 11). Vacío si no es técnico, sin consultar; para un técnico, una sola consulta.
     */
    @Transactional(readOnly = true)
    public List<Long> teamIdsOf(User user) {
        if (user.getRole() != Role.TECHNICIAN) {
            return List.of();
        }
        return teamMembers.findActiveTeamIdsOf(user.getId(), Role.TECHNICIAN);
    }

    private Map<Long, List<UserDepartmentName>> departmentsOf(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return memberships.findActiveDepartmentNames(userIds, Role.TECHNICIAN).stream()
                .collect(Collectors.groupingBy(UserDepartmentName::userId));
    }
}
