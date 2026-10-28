package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.Category;

public record CategoryResponse(Long id, String name, Long departmentId, boolean active) {

    static CategoryResponse from(Category category) {
        return new CategoryResponse(category.getId(), category.getName(), category.getDepartmentId(),
                category.isActive());
    }
}
