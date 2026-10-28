package com.urbanpulse.backend.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    List<Department> findAllByOrderByNameAsc();

    List<Department> findAllByActiveTrueOrderByNameAsc();

    boolean existsByIdAndActiveTrue(Long id);
}
