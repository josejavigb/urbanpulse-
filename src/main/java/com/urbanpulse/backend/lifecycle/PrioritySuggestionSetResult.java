package com.urbanpulse.backend.lifecycle;

/**
 * Resultado de fijar una sugerencia (plan 012, decisión 2): created es true si la categoría no tenía, para que el
 * controlador responda 201 con Location; si la sustituye o ya era la misma, 200.
 */
public record PrioritySuggestionSetResult(PrioritySuggestionResponse suggestion, boolean created) {
}
