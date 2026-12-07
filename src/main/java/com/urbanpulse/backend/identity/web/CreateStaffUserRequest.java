package com.urbanpulse.backend.identity.web;

import com.urbanpulse.backend.identity.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Alta de una cuenta de personal por el ADMIN (spec identity/012). Las mismas reglas que el registro para el nombre,
 * el correo y la contraseña; el rol, OPERATOR, TECHNICIAN o AUDITOR (spec identity/013); los departamentos, opcionales
 * y solo para técnicos.
 * El correo se normaliza al construir el record, antes de validarlo, como en RegisterRequest.
 */
record CreateStaffUserRequest(
        @NotBlank @Size(max = 100) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8) @MaxBytes(72) String password, // BCrypt no admite más de 72 bytes
        @Schema(allowableValues = {"OPERATOR", "TECHNICIAN", "AUDITOR"}) @NotNull
        @Pattern(regexp = "OPERATOR|TECHNICIAN|AUDITOR", message = "solo se pueden crear operadores, técnicos y auditores")
        String role,
        @Size(max = 20) List<@NotNull @Positive Long> departmentIds) {

    CreateStaffUserRequest {
        email = User.normalizeEmail(email);
    }
}
