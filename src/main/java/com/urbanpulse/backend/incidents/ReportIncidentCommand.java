package com.urbanpulse.backend.incidents;

/** Datos para registrar una incidencia; el que reporta lo pone la fachada (usuario actual). */
public record ReportIncidentCommand(
        String title,
        String description,
        Long categoryId,
        double latitude,
        double longitude,
        LocationSource locationSource,
        Double accuracyMeters
) {
}
