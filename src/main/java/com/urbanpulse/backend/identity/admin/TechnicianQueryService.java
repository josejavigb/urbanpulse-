package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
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
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Los técnicos con sus departamentos, para el ADMIN (spec identity/011, criterios 13 y 17), y los departamentos de
 * un usuario para su perfil (criterio 14).
 */
@Service
public class TechnicianQueryService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository userRepository;
    private final UserDepartmentRepository memberships;
    private final CurrentUserService currentUserService;

    TechnicianQueryService(UserRepository userRepository, UserDepartmentRepository memberships,
                           CurrentUserService currentUserService) {
        this.userRepository = userRepository;
        this.memberships = memberships;
        this.currentUserService = currentUserService;
    }

    /** Un técnico de la página, con sus departamentos activos ordenados por nombre. */
    public record TechnicianView(User user, List<UserDepartmentName> departments) {
    }

    /**
     * Los técnicos, del más reciente al más antiguo, paginados por cursor como la auditoría. Los departamentos de
     * toda la página se leen en una sola consulta. El controlador valida pageSize (1-100).
     */
    @Transactional(readOnly = true)
    public CursorPage<TechnicianView> findTechnicians(int pageSize, String pageToken) {
        currentUserService.requireAnyRole(Role.ADMIN);
        PageCursor cursor = pageToken == null ? null : PageCursor.decode(pageToken);

        List<Specification<User>> filters = new ArrayList<>();
        filters.add((root, query, cb) -> cb.equal(root.get("role"), Role.TECHNICIAN));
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
                .map(user -> new TechnicianView(user, departments.getOrDefault(user.getId(), List.of())))
                .toList(), page.nextPageToken());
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

    /** Los departamentos activos del usuario, ordenados por nombre. Vacío si no es técnico, sin consultar. */
    @Transactional(readOnly = true)
    public List<UserDepartmentName> departmentsOf(User user) {
        if (user.getRole() != Role.TECHNICIAN) {
            return List.of();
        }
        return memberships.findActiveDepartmentNames(List.of(user.getId()), Role.TECHNICIAN);
    }

    private Map<Long, List<UserDepartmentName>> departmentsOf(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return memberships.findActiveDepartmentNames(userIds, Role.TECHNICIAN).stream()
                .collect(Collectors.groupingBy(UserDepartmentName::userId));
    }
}
