package com.urbanpulse.backend.search.web;

import jakarta.validation.constraints.Size;

public record DuplicateDecisionRequest(@Size(max = 500) String reason) {}
