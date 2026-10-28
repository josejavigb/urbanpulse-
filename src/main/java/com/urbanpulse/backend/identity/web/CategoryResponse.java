package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.Category;

public record CategoryResponse(Long id, String name) {

    static CategoryResponse from(Category category) {
        return new CategoryResponse(category.getId(), category.getName());
    }
}
