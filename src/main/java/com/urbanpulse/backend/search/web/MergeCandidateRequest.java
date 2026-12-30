package com.urbanpulse.backend.search.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Unir desde un candidato (spec search/016): la superviviente, una de las dos del candidato, y el motivo opcional. */
public record MergeCandidateRequest(@NotNull Long survivorIncidentId, @Size(max = 500) String reason) {}
