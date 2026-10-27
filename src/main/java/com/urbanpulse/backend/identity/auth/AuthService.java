package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Registro e inicio de sesión (spec identity/003, RF01).
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Crea siempre una cuenta de ciudadano: el personal no se registra por aquí. El correo llega normalizado.
     * El índice único decide si el correo ya existe, así que también cubre dos registros a la vez.
     */
    @Transactional
    public User register(String email, String password, String fullName) {
        User user = User.register(email, passwordEncoder.encode(password), fullName, Role.CITIZEN, Instant.now());
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new EmailAlreadyRegisteredException();
        }
    }
}
