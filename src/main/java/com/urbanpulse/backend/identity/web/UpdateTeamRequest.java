package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.Size;

/** Con name null, el nombre no cambia. Se valida ya sin espacios alrededor, tal como se guarda (spec identity/014). */
public record UpdateTeamRequest(@Size(min = 1, max = 100) String name) {

    public UpdateTeamRequest {
        name = name == null ? null : name.strip();
    }
}
