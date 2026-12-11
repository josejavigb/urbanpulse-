package com.urbanpulse.backend.identity.admin;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartment;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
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

/**
 * El ADMIN fija los departamentos de un técnico (spec identity/011, criterios 7 a 12). La lista sustituye a la
 * anterior y el cambio se audita, solo si cambia algo (spec identity/008). Al perder un departamento, el técnico sale
 * de sus equipos en la misma transacción (spec identity/014, decisión 5).
 */
@Service
public class TechnicianDepartmentService {

    private final UserRepository userRepository;
    private final ActiveDepartments activeDepartments;
    private final UserDepartmentRepository memberships;
    private final TeamMemberRepository teamMembers;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher events;

    TechnicianDepartmentService(UserRepository userRepository, ActiveDepartments activeDepartments,
                                UserDepartmentRepository memberships, TeamMemberRepository teamMembers,
                                CurrentUserService currentUserService, ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.activeDepartments = activeDepartments;
        this.memberships = memberships;
        this.teamMembers = teamMembers;
        this.currentUserService = currentUserService;
        this.events = events;
    }

    /**
     * Sustituye los departamentos activos del técnico y devuelve los que tiene después, ordenados por nombre. Los ids
     * repetidos cuentan una sola vez. Las pertenencias a departamentos dados de baja no se tocan: vuelven a contar si
     * el departamento se reactiva (Q-3), y tampoco sus equipos en ellos. Si pierde departamentos, sale de los equipos de
     * esos departamentos, activos o de baja, y el detalle de la auditoría lo dice (spec identity/014, criterios 22 a 26).
     */
    @Transactional
    public List<UserDepartmentName> setDepartments(Long userId, Collection<Long> departmentIds) {
        currentUserService.requireAnyRole(Role.ADMIN);
        Long actorId = currentUserService.currentUserId();
        User user = userRepository.findForUpdateById(userId).orElseThrow(UserNotFoundException::new);
        if (user.getRole() != Role.TECHNICIAN) {
            throw new UserNotTechnicianException();
        }
        Set<Long> requested = activeDepartments.require(departmentIds);

        Set<Long> before = new TreeSet<>(memberships.findActiveDepartmentIds(userId, Role.TECHNICIAN));
        if (!before.equals(requested)) {
            List<Long> removed = before.stream().filter(id -> !requested.contains(id)).toList();
            String detail = "Departamentos: " + ActiveDepartments.describe(before) + " → "
                    + ActiveDepartments.describe(requested);
            if (!removed.isEmpty()) {
                List<Long> leftTeams = teamMembers.findTeamIdsOfUserInDepartments(userId, removed);
                if (!leftTeams.isEmpty()) {
                    teamMembers.deleteFromTeamsOfDepartments(userId, removed);
                    detail += ". Sale de los equipos: " + ActiveDepartments.describe(new TreeSet<>(leftTeams));
                }
                memberships.deleteMemberships(userId, removed);
            }
            memberships.saveAll(requested.stream().filter(id -> !before.contains(id))
                    .map(id -> UserDepartment.of(userId, id)).toList());
            events.publishEvent(AuditableAction.of(actorId, "USER_DEPARTMENTS_CHANGED", "USER", userId, detail,
                    Instant.now()));
        }
        return memberships.findActiveDepartmentNames(List.of(userId), Role.TECHNICIAN);
    }

}
