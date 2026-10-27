package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.CurrentUserService;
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
    private final JwtTokenService tokenService;
    private final CurrentUserService currentUserService;
    // Se compara con él cuando el correo no existe, para que la respuesta tarde lo mismo que con un correo real
    private final String unknownUserHash;

    AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtTokenService tokenService,
                CurrentUserService currentUserService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.currentUserService = currentUserService;
        this.unknownUserHash = passwordEncoder.encode("contrasena-de-un-usuario-que-no-existe");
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

    /**
     * Devuelve el token de acceso. El correo llega normalizado.
     */
    @Transactional(readOnly = true)
    public String login(String email, String password) {
        User user = userRepository.findByEmail(email).orElse(null);
        String hash = user != null ? user.getPasswordHash() : unknownUserHash;
        boolean matches = passwordEncoder.matches(password, hash);
        if (user == null || !matches) {
            throw new InvalidCredentialsException();
        }
        return tokenService.issue(user);
    }

    /**
     * El usuario del token. Si ya no existe, el token tampoco vale.
     */
    @Transactional(readOnly = true)
    public User currentUser() {
        return userRepository.findById(currentUserService.currentUserId())
                .orElseThrow(InvalidTokenException::new);
    }
}
