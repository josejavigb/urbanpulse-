package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Los técnicos del equipo, que sustituyen a los que tenía (spec identity/014). Vacía, sin ninguno. */
record TeamMembersRequest(@NotNull @Size(max = 50) List<@NotNull @Positive Long> memberIds) {
}
