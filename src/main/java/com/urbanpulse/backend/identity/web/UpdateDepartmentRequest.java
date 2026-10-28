package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.Size;

/**
 * Los campos null no cambian. El nombre se valida ya sin espacios alrededor, tal como se guarda.
 */
public record UpdateDepartmentRequest(@Size(min = 1, max = 100) String name) {

    public UpdateDepartmentRequest {
        name = name == null ? null : name.strip();
    }
}
