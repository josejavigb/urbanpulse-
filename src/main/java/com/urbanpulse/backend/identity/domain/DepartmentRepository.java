package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    List<Department> findAllByOrderByNameAsc();

    List<Department> findAllByActiveTrueOrderByNameAsc();

    boolean existsByIdAndActiveTrue(Long id);

    // SELECT ... FOR UPDATE: la baja del departamento y el alta o el cambio de sus categorías no se cruzan
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Department> findForUpdateById(Long id);
}
