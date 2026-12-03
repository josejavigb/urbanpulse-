package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;

/** Clave de {@link UserDepartment}: un usuario y un departamento (spec identity/011). */
@Embeddable
public record UserDepartmentId(
        @Column(name = "user_id", nullable = false) Long userId,
        @Column(name = "department_id", nullable = false) Long departmentId) implements Serializable {
}
