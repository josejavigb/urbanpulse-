package com.urbanpulse.backend.lifecycle;

/** Plazo de cierre automático de una categoría, en días; quién lo fijó está en la auditoría (specs 017 y 023). */
public record AutoCloseDeadlineResponse(Long categoryId, int days) {
}
