package com.urbanpulse.backend.identity.domain;

import com.urbanpulse.backend.identity.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Usuario de la aplicación (spec identity/003, RF01). Es de P1: otros bloques lo referencian por id.
 * Nunca guarda la contraseña, solo su hash BCrypt.
 */
@Entity
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Column(nullable = false, length = 60)
    private String passwordHash;

    @Column(nullable = false, length = 100)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Única forma de crear un usuario. El correo se normaliza aquí, sea quien sea quien lo cree.
     * createdAt se trunca a microsegundos, la precisión de la columna.
     */
    public static User register(String email, String passwordHash, String fullName, Role role, Instant createdAt) {
        User user = new User();
        user.email = normalizeEmail(email);
        user.passwordHash = passwordHash;
        user.fullName = fullName;
        user.role = role;
        user.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        return user;
    }

    /**
     * El correo se guarda y se busca sin espacios alrededor y en minúsculas (spec identity/003): el índice único
     * de la columna no distingue variantes.
     */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
