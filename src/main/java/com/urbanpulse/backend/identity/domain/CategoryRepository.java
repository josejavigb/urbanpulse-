package com.urbanpulse.backend.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByOrderByNameAsc();

    List<Category> findAllByActiveTrueOrderByNameAsc();

    boolean existsByIdAndActiveTrue(Long id);

    boolean existsByDepartmentIdAndActiveTrue(Long departmentId);
}
