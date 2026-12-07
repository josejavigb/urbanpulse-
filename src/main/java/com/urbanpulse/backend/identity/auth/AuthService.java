package com.urbanpulse.backend.identity.auth;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.InvalidTokenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Registro e inicio de sesión (spec identity/003, RF01).
 * Sin @Transactional: BCrypt tarda ~100 ms y no debe ocupar una conexión de la base de datos mientras calcula;
 * cada llamada al repositorio ya tiene su propia transacción.
 */
@Service
public class AuthService {

    private static final String EMAIL_UNIQUE_CONSTRAINT = "users_email_key";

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

    /** Crea siempre una cuenta de ciudadano: el personal lo da de alta el ADMIN (spec identity/012). */
    public User register(String email, String password, String fullName) {
        return createAccount(email, password, fullName, Role.CITIZEN);
    }

    /**
     * Crea una cuenta con la contraseña cifrada con BCrypt: la usan el registro y el alta de personal (spec
     * identity/012). El índice único decide si el correo ya existe, así que también cubre dos altas a la vez.
     *
     * @throws EmailAlreadyRegisteredException si ya hay una cuenta con ese correo (409 EMAIL_ALREADY_REGISTERED)
     */
    public User createAccount(String email, String password, String fullName, Role role) {
        User user = User.register(email, passwordEncoder.encode(password), fullName, role, Instant.now());
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (e.getMessage() != null && e.getMessage().contains(EMAIL_UNIQUE_CONSTRAINT)) {
                throw new EmailAlreadyRegisteredException();
            }
            throw e;
        }
    }

    /**
     * Devuelve el token de acceso.
     */
    public String login(String email, String password) {
        User user = userRepository.findByEmail(User.normalizeEmail(email)).orElse(null);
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
    public User currentUser() {
        return userRepository.findById(currentUserService.currentUserId())
                .orElseThrow(InvalidTokenException::new);
    }
}
