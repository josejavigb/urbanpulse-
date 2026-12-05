package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;

import java.time.Instant;
import java.util.List;

/** El usuario que ha iniciado sesión. departments: sus departamentos activos si es técnico (spec identity/011). */
public record UserResponse(Long id, String email, String fullName, String role, Instant createdAt,
                           List<DepartmentSummary> departments) {

    static UserResponse from(User user, List<UserDepartmentName> departments) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole().name(),
                user.getCreatedAt(), departments.stream().map(DepartmentSummary::from).toList());
    }
}
