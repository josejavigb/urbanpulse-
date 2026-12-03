package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    // El correo se guarda normalizado: quien busca tiene que normalizarlo antes con User.normalizeEmail
    Optional<User> findByEmail(String email);

    // SELECT ... FOR UPDATE: dos cambios a la vez de los departamentos de un técnico no se cruzan (spec identity/011)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findForUpdateById(Long id);
}
