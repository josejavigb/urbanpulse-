package com.urbanpulse.backend.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Parámetros de GET /api/v1/users (spec identity/011). Por ahora solo se listan técnicos: la #210 ampliará la lista al
 * resto del personal. pageSize vale 20 por defecto.
 */
record UserListQuery(
        @Schema(allowableValues = "TECHNICIAN") @NotNull(message = "role es obligatorio")
        @Pattern(regexp = "TECHNICIAN", message = "por ahora solo se pueden listar técnicos") String role,
        @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize, String pageToken) {

    UserListQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }
}
