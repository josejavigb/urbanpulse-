package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;

import java.time.Instant;
import java.util.List;

/**
 * El usuario que ha iniciado sesión. departments: sus departamentos activos si es técnico (spec identity/011). teamIds:
 * los ids de sus equipos activos si es técnico, con la misma regla que la fachada (spec identity/014, decisión 11).
 */
public record UserResponse(Long id, String email, String fullName, String role, Instant createdAt,
                           List<DepartmentSummary> departments, List<Long> teamIds) {

    static UserResponse from(User user, List<UserDepartmentName> departments, List<Long> teamIds) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole().name(),
                user.getCreatedAt(), departments.stream().map(DepartmentSummary::from).toList(), List.copyOf(teamIds));
    }
}
