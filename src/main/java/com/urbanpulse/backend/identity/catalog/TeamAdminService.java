package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.InvalidTeamMemberException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.TeamNameTakenException;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMember;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Gestión de los equipos de técnicos por el ADMIN (spec identity/014). Como los catálogos (CatalogAdminService), el
 * rol se comprueba antes de buscar nada, y cada cambio real se publica en la auditoría dentro de la transacción,
 * después de guardar: lo que falla o no cambia nada no deja rastro (criterios 20 y 21).
 */
@Service
public class TeamAdminService {

    private static final String TEAM = "TEAM";
    private static final String TEAM_NAME_UNIQUE_INDEX = "teams_department_name_key";

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final UserDepartmentRepository userDepartmentRepository;
    private final CurrentUserService currentUserService;
    private final ApplicationEventPublisher events;

    TeamAdminService(TeamRepository teamRepository, TeamMemberRepository teamMemberRepository,
                     DepartmentRepository departmentRepository, UserRepository userRepository,
                     UserDepartmentRepository userDepartmentRepository, CurrentUserService currentUserService,
                     ApplicationEventPublisher events) {
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.departmentRepository = departmentRepository;
        this.userRepository = userRepository;
        this.userDepartmentRepository = userDepartmentRepository;
        this.currentUserService = currentUserService;
        this.events = events;
    }

    /**
     * Crea un equipo activo y sin miembros en un departamento activo (criterios 1, 3 y 4). El departamento se bloquea,
     * como al crear una categoría, para que no se dé de baja a la vez.
     */
    @Transactional
    public Team createTeam(Long departmentId, String name) {
        Long actorId = requireAdmin();
        Department department = departmentRepository.findForUpdateById(departmentId)
                .orElseThrow(DepartmentNotFoundException::new);
        if (!department.isActive()) {
            throw new InvalidDepartmentException();
        }
        String stripped = name.strip();
        if (teamRepository.existsByDepartmentIdAndNameIgnoreCase(departmentId, stripped)) {
            throw new TeamNameTakenException();
        }
        Team created = save(Team.create(departmentId, stripped));
        audit(actorId, "TEAM_CREATED", created.getId(),
                "Nombre: '" + created.getName() + "'. Departamento: " + departmentId);
        return created;
    }

    /** Con name null o con el mismo nombre, no cambia nada (criterio 2). */
    @Transactional
    public Team renameTeam(Long teamId, String name) {
        Long actorId = requireAdmin();
        Team team = findTeam(teamId);
        if (name == null || name.strip().equals(team.getName())) {
            return team;
        }
        String stripped = name.strip();
        if (teamRepository.existsByDepartmentIdAndNameIgnoreCaseAndIdNot(team.getDepartmentId(), stripped, teamId)) {
            throw new TeamNameTakenException();
        }
        String oldName = team.getName();
        team.rename(stripped);
        Team saved = save(team);
        audit(actorId, "TEAM_UPDATED", teamId, "Nombre: '" + oldName + "' → '" + saved.getName() + "'");
        return saved;
    }

    /** Se puede siempre, también con el departamento de baja. Conserva los miembros. Repetir no da error (criterio 6). */
    @Transactional
    public Team deactivateTeam(Long teamId) {
        Long actorId = requireAdmin();
        Team team = findTeam(teamId);
        if (team.deactivate()) {
            audit(actorId, "TEAM_DEACTIVATED", teamId, "Nombre: '" + team.getName() + "'");
        }
        return team;
    }

    /**
     * Solo si su departamento está activo, como al reactivar una categoría (criterio 7). Vuelve con sus miembros.
     * Repetir no da error.
     */
    @Transactional
    public Team activateTeam(Long teamId) {
        Long actorId = requireAdmin();
        Team team = findTeam(teamId);
        requireActiveDepartment(team);
        if (team.activate()) {
            audit(actorId, "TEAM_ACTIVATED", teamId, "Nombre: '" + team.getName() + "'");
        }
        return team;
    }

    /**
     * Sustituye los miembros del equipo (criterios 8 a 10 y 12). Bloquea el equipo, su departamento y después a cada técnico en orden de
     * id, con el mismo bloqueo que setDepartments: si los dos se cruzan, uno espera al otro, y un técnico que pierde el
     * departamento nunca queda en el equipo. Vale también con el equipo de baja, no con el departamento de baja.
     */
    @Transactional
    public Team setMembers(Long teamId, Collection<Long> memberIds) {
        Long actorId = requireAdmin();
        Team team = findTeam(teamId);
        requireActiveDepartment(team);
        Set<Long> requested = new TreeSet<>(memberIds);
        for (Long userId : requested) {
            requireTechnicianOf(userId, team.getDepartmentId());
        }
        Set<Long> before = new TreeSet<>(teamMemberRepository.findMemberIds(teamId));
        if (!before.equals(requested)) {
            teamMemberRepository.deleteByTeamId(teamId);
            teamMemberRepository.saveAll(requested.stream().map(userId -> TeamMember.of(teamId, userId)).toList());
            audit(actorId, "TEAM_MEMBERS_CHANGED", teamId, "Miembros: " + describe(before) + " → " + describe(requested));
        }
        return team;
    }

    private void requireTechnicianOf(Long userId, Long departmentId) {
        User user = userRepository.findForUpdateById(userId).orElseThrow(InvalidTeamMemberException::new);
        if (user.getRole() != Role.TECHNICIAN
                || !userDepartmentRepository.findActiveDepartmentIds(userId, Role.TECHNICIAN).contains(departmentId)) {
            throw new InvalidTeamMemberException();
        }
    }

    // Los ids para el detalle de la auditoría: "1, 2", o "ninguno", como los departamentos de un técnico
    private static String describe(Set<Long> ids) {
        return ids.isEmpty() ? "ninguno" : ids.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    /**
     * Toda escritura bloquea el equipo: Team no tiene @Version, y sin el bloqueo un renombrado y una baja a la vez
     * podrían deshacer el uno al otro.
     */
    private Team findTeam(Long teamId) {
        return teamRepository.findForUpdateById(teamId).orElseThrow(TeamNotFoundException::new);
    }

    /** Bloquea el departamento, como createTeam, para que no se dé de baja a la vez (criterios 7 y 10). */
    private void requireActiveDepartment(Team team) {
        if (departmentRepository.findForUpdateById(team.getDepartmentId()).filter(Department::isActive).isEmpty()) {
            throw new InvalidDepartmentException();
        }
    }

    // El rol y el actor se leen una sola vez, al empezar, como en CatalogAdminService
    private Long requireAdmin() {
        currentUserService.requireAnyRole(Role.ADMIN);
        return currentUserService.currentUserId();
    }

    private Team save(Team team) {
        return CatalogAdminService.saveOrThrow(teamRepository, team, TEAM_NAME_UNIQUE_INDEX, TeamNameTakenException::new);
    }

    private void audit(Long actorId, String action, Long teamId, String detail) {
        events.publishEvent(AuditableAction.of(actorId, action, TEAM, teamId, detail, Instant.now()));
    }
}
