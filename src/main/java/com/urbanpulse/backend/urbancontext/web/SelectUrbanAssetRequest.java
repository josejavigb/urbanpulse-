package com.urbanpulse.backend.urbancontext.web;

import com.urbanpulse.backend.urbancontext.UrbanSource;
import jakarta.validation.constraints.*;

public record SelectUrbanAssetRequest(@NotBlank @Size(max = 200) String externalId,
                                     @NotNull UrbanSource source) {}
