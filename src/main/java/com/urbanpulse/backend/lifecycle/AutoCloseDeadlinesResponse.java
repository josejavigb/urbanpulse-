package com.urbanpulse.backend.lifecycle;

import java.util.List;

/**
 * Listado de los plazos de cierre (spec lifecycle/017, decisión 13). defaultDays: el plazo general
 * (urbanpulse.lifecycle.auto-close-days), para las categorías sin plazo propio.
 */
public record AutoCloseDeadlinesResponse(int defaultDays, List<AutoCloseDeadlineResponse> deadlines) {
}
