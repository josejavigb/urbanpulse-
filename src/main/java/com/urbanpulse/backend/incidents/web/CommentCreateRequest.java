package com.urbanpulse.backend.incidents.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CommentCreateRequest(@NotBlank @Size(max = 2000) String body) {
}
