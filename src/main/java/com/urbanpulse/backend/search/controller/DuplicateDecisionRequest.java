package com.urbanpulse.backend.search.controller;

import jakarta.validation.constraints.Size;

public record DuplicateDecisionRequest(@Size(max = 500) String reason) {}
