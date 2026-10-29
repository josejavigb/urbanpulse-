package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.User;

import java.time.Instant;

public record UserResponse(Long id, String email, String fullName, String role, Instant createdAt) {

    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole().name(),
                user.getCreatedAt());
    }
}
