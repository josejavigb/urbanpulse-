package com.urbanpulse.audit.web;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Clave de servicio que el monolito envía en X-Service-Key (ADR-0023). Sin ella el servicio no arranca. */
@ConfigurationProperties("audit")
@Validated
public record ServiceKeyProperties(@NotBlank String serviceKey) {
}
