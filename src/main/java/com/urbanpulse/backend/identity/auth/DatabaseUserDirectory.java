package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;

/**
 * Directorio de usuarios a partir de la base de datos (specs identity/009 e identity/011). El correo es un dato
 * personal: no se escribe en los logs. Las consultas no capturan errores: un fallo llega al llamante, nunca como
 * conjunto vacío.
 */
@Service
@Transactional(readOnly = true)
class DatabaseUserDirectory implements UserDirectory {

    private final UserRepository userRepository;
    private final UserDepartmentRepository userDepartmentRepository;

    DatabaseUserDirectory(UserRepository userRepository, UserDepartmentRepository userDepartmentRepository) {
        this.userRepository = userRepository;
        this.userDepartmentRepository = userDepartmentRepository;
    }

    @Override
    public Optional<String> emailOf(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getEmail);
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
}
