package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** El nombre del equipo nuevo, que se valida ya sin espacios alrededor, tal como se guarda (spec identity/014). */
public record CreateTeamRequest(@NotBlank @Size(max = 100) String name) {

    public CreateTeamRequest {
        name = name == null ? null : name.strip();
    }
}
