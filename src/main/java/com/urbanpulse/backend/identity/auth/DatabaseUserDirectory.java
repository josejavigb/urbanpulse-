package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.domain.Team;
import com.urbanpulse.backend.identity.domain.TeamMemberRepository;
import com.urbanpulse.backend.identity.domain.TeamRepository;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;

/**
 * Directorio de usuarios a partir de la base de datos (specs identity/009, identity/011 e identity/014). El correo es un dato
 * personal: no se escribe en los logs. Las consultas no capturan errores: un fallo llega al llamante, nunca como
 * conjunto vacío.
 */
@Service
@Transactional(readOnly = true)
class DatabaseUserDirectory implements UserDirectory {

    private final UserRepository userRepository;
    private final UserDepartmentRepository userDepartmentRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;

    DatabaseUserDirectory(UserRepository userRepository, UserDepartmentRepository userDepartmentRepository,
                          TeamRepository teamRepository, TeamMemberRepository teamMemberRepository) {
        this.userRepository = userRepository;
        this.userDepartmentRepository = userDepartmentRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
    }

    @Override
    public Optional<String> emailOf(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getEmail);
    }

    @Override
    public Optional<String> nameOf(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getFullName);
    }

    @Override
    public Optional<Role> roleOf(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getRole);
    }

    @Override
    public Set<Long> departmentIdsOf(Long userId) {
        if (userId == null) {
            return Set.of();
        }
        return Set.copyOf(userDepartmentRepository.findActiveDepartmentIds(userId, Role.TECHNICIAN));
    }

    @Override
    public Set<Long> technicianIdsIn(Long departmentId) {
        if (departmentId == null) {
            return Set.of();
        }
        return Set.copyOf(userDepartmentRepository.findUserIdsInActiveDepartment(departmentId, Role.TECHNICIAN));
    }

    @Override
    public Optional<Long> departmentOfTeam(Long teamId) {
        if (teamId == null) {
            return Optional.empty();
        }
        return teamRepository.findActiveDepartmentIdOf(teamId);
    }

    @Override
    public Set<Long> memberIdsOf(Long teamId) {
        if (teamId == null) {
            return Set.of();
        }
        return Set.copyOf(teamMemberRepository.findActiveMemberIds(teamId, Role.TECHNICIAN));
    }

    @Override
    public Optional<String> teamNameOf(Long teamId) {
        if (teamId == null) {
            return Optional.empty();
        }
        return teamRepository.findById(teamId).map(Team::getName);
    }
}
