package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Directorio de usuarios a partir de la base de datos (spec identity/009). El correo es un dato personal: no se
 * escribe en los logs.
 */
@Service
class DatabaseUserDirectory implements UserDirectory {

    private final UserRepository userRepository;

    DatabaseUserDirectory(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> emailOf(Long userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(User::getEmail);
    }
}
