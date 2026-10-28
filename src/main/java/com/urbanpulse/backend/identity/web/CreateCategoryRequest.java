package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * El nombre se valida ya sin espacios alrededor, tal como se guarda.
 */
public record CreateCategoryRequest(@NotBlank @Size(max = 100) String name, @NotNull Long departmentId) {

    public CreateCategoryRequest {
        name = name == null ? null : name.strip();
    }
}
