package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Sin campo role: si el cuerpo lo trae, se ignora y la cuenta es de ciudadano (spec identity/003, criterio 2).
 * El correo se normaliza al construir el record, antes de validarlo.
 */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8, max = 72) String password, // BCrypt ignora lo que pasa de 72 bytes
        @NotBlank @Size(max = 100) String fullName) {

    public RegisterRequest {
        email = EmailNormalizer.normalize(email);
    }
}
