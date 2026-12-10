package com.urbanpulse.backend.identity.catalog;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.TeamNotFoundException;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMemberName;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.TechnicianName;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Consulta de los equipos (spec identity/014, criterios 13 a 18). El rol va antes que el departamento o el equipo,
 * para que un 403 no revele si existen. Leer no deja auditoría.
 */
@Service
@Transactional(readOnly = true)
public class TeamQueryService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final DepartmentRepository departmentRepository;
    private final CurrentUserService currentUserService;

    TeamQueryService(TeamRepository teamRepository, TeamMemberRepository teamMemberRepository,
                     DepartmentRepository departmentRepository, CurrentUserService currentUserService) {
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.departmentRepository = departmentRepository;
        this.currentUserService = currentUserService;
    }

    /**
     * Los equipos activos del departamento por nombre, para OPERATOR y ADMIN; de un departamento de baja, ninguno. Con
     * includeInactive, solo para ADMIN, también los de baja y aunque el departamento esté de baja. Un número fijo de
     * consultas: los equipos y, si hay alguno, los miembros de todos ellos (decisión 10).
     */
    public List<TeamView> departmentTeams(Long departmentId, boolean includeInactive) {
        currentUserService.requireAnyRole(Role.OPERATOR, Role.ADMIN);
        if (includeInactive) {
            currentUserService.requireAnyRole(Role.ADMIN);
        }
        Department department = departmentRepository.findById(departmentId)
                .orElseThrow(DepartmentNotFoundException::new);
        if (!includeInactive && !department.isActive()) {
            return List.of();
        }
        List<Team> teams = includeInactive
                ? teamRepository.findAllByDepartmentIdOrderByNameAscIdAsc(departmentId)
                : teamRepository.findAllByDepartmentIdAndActiveTrueOrderByNameAscIdAsc(departmentId);
        return withMembers(teams);
    }

    /** Un equipo, activo o de baja, con sus miembros: solo para ADMIN (criterio 16). */
    public TeamView team(Long teamId) {
        currentUserService.requireAnyRole(Role.ADMIN);
        return withMembers(teamRepository.findById(teamId).orElseThrow(TeamNotFoundException::new));
    }

    /** El equipo con sus miembros, para la respuesta de una acción del ADMIN, que ya ha comprobado el rol. */
    public TeamView withMembers(Team team) {
        return withMembers(List.of(team)).get(0);
    }

    private List<TeamView> withMembers(List<Team> teams) {
        if (teams.isEmpty()) {
            return List.of();
        }
        Map<Long, List<TechnicianName>> members = teamMemberRepository
                .findMemberNames(teams.stream().map(Team::getId).toList()).stream()
                .collect(Collectors.groupingBy(TeamMemberName::teamId,
                        Collectors.mapping(member -> new TechnicianName(member.userId(), member.fullName()),
                                Collectors.toList())));
        return teams.stream().map(team -> new TeamView(team, members.getOrDefault(team.getId(), List.of()))).toList();
    }
}
