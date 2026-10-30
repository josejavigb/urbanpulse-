package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * El nombre se valida ya sin espacios alrededor, tal como se guarda.
 */
public record CreateDepartmentRequest(@NotBlank @Size(max = 100) String name) {

    public CreateDepartmentRequest {
        name = name == null ? null : name.strip();
    }
}
