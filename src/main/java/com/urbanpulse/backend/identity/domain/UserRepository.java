package com.urbanpulse.backend.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    // El correo se guarda normalizado: quien busca tiene que normalizarlo antes con User.normalizeEmail
    Optional<User> findByEmail(String email);
}
