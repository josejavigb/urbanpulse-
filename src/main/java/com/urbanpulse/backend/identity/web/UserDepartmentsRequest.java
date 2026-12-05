package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Los departamentos de un técnico, que sustituyen a los que tenía (spec identity/011). Vacía, sin ninguno. */
record UserDepartmentsRequest(@NotNull @Size(max = 20) List<@NotNull @Positive Long> departmentIds) {
}
