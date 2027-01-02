package com.urbanpulse.audit;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Sobre común de los eventos que el monolito entrega al servicio (ADR-0023), con los mismos campos que su
 * {@code shared.delivery.EventEnvelope}.
 * <p>
 * {@code data} es un mapa y no un record a propósito: lo que no tiene columna propia no se pierde,
 * porque se guarda en {@code payload}.
 */
public record AuditEventEnvelope(
        @NotNull UUID eventId,
        @NotBlank @Pattern(regexp = AuditEventEnvelope.SNAKE) @Size(max = 64) String type,
        @NotNull @Min(1) Integer version,
        @NotNull Instant occurredAt,
        UUID incidentUuid,          // nulo si la acción no es sobre una incidencia
        @Valid Actor actor,         // nulo en acciones del sistema
        Map<String, Object> data) { // nunca nulo: {} si no trae nada

    static final String SNAKE = "[A-Z][A-Z0-9_]*";
    private static final String UUID_TEXT = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    public AuditEventEnvelope {
        data = data == null ? Map.of() : data;
    }

    public record Actor(@NotNull Long id, @NotBlank @Size(max = 32) String role, @Size(max = 200) String name) {
    }

    // Los dos estados van juntos o ninguno.
    @JsonIgnore
    @AssertTrue(message = "fromStatus y toStatus van juntos")
    public boolean isStatusPairValid() {
        return (data.get("fromStatus") == null) == (data.get("toStatus") == null);
    }

    @JsonIgnore
    @AssertTrue(message = "fromStatus y toStatus deben ser texto de 32 caracteres como máximo")
    public boolean isStatusValuesValid() {
        return textUpTo("fromStatus", 32) && textUpTo("toStatus", 32);
    }

    @JsonIgnore
    @AssertTrue(message = "detail debe ser texto de 2000 caracteres como máximo")
    public boolean isDetailValid() {
        return textUpTo("detail", 2000);
    }

    @JsonIgnore
    @AssertTrue(message = "resourceType debe ser texto en MAYÚSCULAS_SNAKE de 64 caracteres como máximo")
    public boolean isResourceTypeValid() {
        Object value = data.get("resourceType");
        return value == null || value instanceof String text && text.length() <= 64 && text.matches(SNAKE);
    }

    @JsonIgnore
    @AssertTrue(message = "resourceId debe ser un número entero")
    public boolean isResourceIdValid() {
        Object value = data.get("resourceId");
        return value == null || value instanceof Integer || value instanceof Long;
    }

    // Con UUID.fromString no basta: acepta "1-1-1-1-1", y PostgreSQL no
    @JsonIgnore
    @AssertTrue(message = "relatedIncidentUuid debe ser un UUID")
    public boolean isRelatedIncidentUuidValid() {
        Object value = data.get("relatedIncidentUuid");
        return value == null || value instanceof String text && text.matches(UUID_TEXT);
    }

    // Ausente o nulo vale; si tiene valor, debe ser texto de hasta max caracteres.
    private boolean textUpTo(String key, int max) {
        Object value = data.get(key);
        return value == null || value instanceof String text && text.length() <= max;
    }
}
