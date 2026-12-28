package com.urbanpulse.backend.incidents.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SplitIncidentRequest(@NotNull Long reportId, @NotBlank @Size(max = 500) String reason) {
}
