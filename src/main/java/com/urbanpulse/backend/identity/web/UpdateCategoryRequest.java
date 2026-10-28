package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.Size;

/**
 * Los campos null no cambian. El nombre se valida ya sin espacios alrededor, tal como se guarda.
 */
public record UpdateCategoryRequest(@Size(min = 1, max = 100) String name, Long departmentId) {

    public UpdateCategoryRequest {
        name = name == null ? null : name.strip();
    }
}
