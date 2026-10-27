package com.urbanpulse.backend.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    // El correo se guarda normalizado: quien llama tiene que normalizar el que busca
    Optional<User> findByEmail(String email);
}
