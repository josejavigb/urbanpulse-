package com.urbanpulse.backend.identity.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

/**
 * Parámetros de GET /api/v1/users (specs identity/011 e identity/012). Sin role se listan todas las cuentas de
 * personal; con role, solo las de ese rol. Nunca se listan ciudadanos. pageSize vale 20 por defecto.
 */
record UserListQuery(
        @Schema(allowableValues = {"OPERATOR", "TECHNICIAN", "ADMIN"})
        @Pattern(regexp = "OPERATOR|TECHNICIAN|ADMIN", message = "solo se listan cuentas de personal") String role,
        @Schema(defaultValue = "20") @Min(1) @Max(100) Integer pageSize, String pageToken) {

    UserListQuery {
        if (pageSize == null) {
            pageSize = 20;
        }
    }
}
