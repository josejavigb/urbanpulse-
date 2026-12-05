package com.urbanpulse.backend.identity.domain;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Pertenencia de un técnico a un departamento (spec identity/011). Solo la crea el ADMIN, y solo para usuarios
 * TECHNICIAN; la pertenencia a un departamento dado de baja se conserva, pero no cuenta.
 */
@Entity
@Table(name = "user_departments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserDepartment {

    @EmbeddedId
    private UserDepartmentId id;

    public static UserDepartment of(Long userId, Long departmentId) {
        UserDepartment membership = new UserDepartment();
        membership.id = new UserDepartmentId(userId, departmentId);
        return membership;
    }
}
