package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotBlank;

/**
 * El correo se normaliza igual que en el registro, así que se puede entrar con otras mayúsculas.
 */
public record LoginRequest(@NotBlank String email, @NotBlank String password) {

    public LoginRequest {
        email = EmailNormalizer.normalize(email);
    }
}
