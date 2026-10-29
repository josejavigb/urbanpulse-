package com.urbanpulse.backend.shared;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Evento común (ADR-0004) para dejar constancia de una acción en el registro de auditoría (spec identity/008,
 * RF18). Cualquier módulo lo publica en su servicio, dentro de la transacción de la acción y solo si la acción
 * cambia algo; identity lo guarda después del commit. Está en shared para que identity no dependa de los demás
 * módulos. Se publica siempre dentro de una transacción: el listener va después del commit, y un evento publicado
 * fuera de una transacción se descarta sin avisar.
 *
 * @param eventId      identifica el evento: si llega dos veces, se guarda una sola
 * @param actorId      quién hace la acción; null en una acción del sistema
 * @param action       qué se hace, en MAYUSCULAS_SNAKE y con el prefijo del recurso (CATEGORY_UPDATED)
 * @param resourceType sobre qué tipo de recurso, en MAYUSCULAS_SNAKE (CATEGORY)
 * @param resourceId   el id del recurso, o null si no tiene
 * @param detail       qué ha cambiado, para que lo lea una persona (hasta 2000 caracteres)
 * @param occurredAt   cuándo pasó la acción
 */
public record AuditableAction(UUID eventId, Long actorId, String action, String resourceType, Long resourceId,
                              String detail, Instant occurredAt) {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_DETAIL_LENGTH = 2000;

    // Un evento mal formado es un error de programación del módulo que lo publica: se rechaza al construirlo
    public AuditableAction {
        if (eventId == null || occurredAt == null) {
            throw new IllegalArgumentException("eventId y occurredAt son obligatorios");
        }
        requireCode("action", action);
        requireCode("resourceType", resourceType);
        if (detail != null && detail.length() > MAX_DETAIL_LENGTH) {
            throw new IllegalArgumentException("detail supera " + MAX_DETAIL_LENGTH + " caracteres");
        }
    }

    /**
     * Un evento con un eventId nuevo.
     */
    public static AuditableAction of(Long actorId, String action, String resourceType, Long resourceId,
                                     String detail, Instant occurredAt) {
        return new AuditableAction(UUID.randomUUID(), actorId, action, resourceType, resourceId, detail, occurredAt);
    }

    private static void requireCode(String field, String value) {
        if (value == null || value.length() > MAX_CODE_LENGTH || !CODE.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " tiene que estar en MAYUSCULAS_SNAKE, con "
                    + MAX_CODE_LENGTH + " caracteres como mucho: " + value);
        }
    }
}
