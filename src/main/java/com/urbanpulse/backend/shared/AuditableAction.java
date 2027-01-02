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
 * <p>
 * La incidencia y los estados los usa el servicio de auditoría (DD-003, spec shared/005). Una publicación guardada
 * antes de que existieran se lee con ellos vacíos.
 *
 * @param eventId      identifica el evento: si llega dos veces, se guarda una sola
 * @param actorId      quién hace la acción; null en una acción del sistema
 * @param action       qué se hace, en MAYUSCULAS_SNAKE y con el prefijo del recurso (CATEGORY_UPDATED)
 * @param resourceType sobre qué tipo de recurso, en MAYUSCULAS_SNAKE (CATEGORY)
 * @param resourceId   el id del recurso, o null si no tiene
 * @param detail       qué ha cambiado, para que lo lea una persona (hasta 2000 caracteres)
 * @param occurredAt   cuándo pasó la acción
 * @param incidentUuid el UUID de la incidencia (ADR-0018), o null si la acción no es sobre una; se añade con
 *                     {@link #withIncident(UUID)}
 * @param fromStatus   el estado de origen de un cambio de estado, en MAYUSCULAS_SNAKE, o null; con
 *                     {@link #withStatusChange(String, String)}
 * @param toStatus     el estado de destino, con fromStatus: los dos o ninguno
 * @param relatedIncidentUuid la otra incidencia de una unión (la absorbida) o de una separación (la nueva), o null; se
 *                     añade con {@link #withRelatedIncident(UUID)}
 */
public record AuditableAction(UUID eventId, Long actorId, String action, String resourceType, Long resourceId,
                              String detail, Instant occurredAt,
                              UUID incidentUuid, String fromStatus, String toStatus,
                              UUID relatedIncidentUuid) {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_DETAIL_LENGTH = 2000;
    private static final int MAX_STATUS_LENGTH = 32;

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
        if ((fromStatus == null) != (toStatus == null)) {
            throw new IllegalArgumentException("fromStatus y toStatus van juntos: los dos o ninguno");
        }
        if (fromStatus != null) {
            requireCode("fromStatus", fromStatus, MAX_STATUS_LENGTH);
            requireCode("toStatus", toStatus, MAX_STATUS_LENGTH);
        }
    }

    /**
     * Un evento con un eventId nuevo.
     */
    public static AuditableAction of(Long actorId, String action, String resourceType, Long resourceId,
                                     String detail, Instant occurredAt) {
        return new AuditableAction(UUID.randomUUID(), actorId, action, resourceType, resourceId, detail, occurredAt,
                null, null, null, null);
    }

    /**
     * Una copia del evento, con el mismo eventId, que dice sobre qué incidencia es la acción.
     */
    public AuditableAction withIncident(UUID incidentUuid) {
        if (incidentUuid == null) {
            throw new IllegalArgumentException("incidentUuid es obligatorio en withIncident");
        }
        return new AuditableAction(eventId, actorId, action, resourceType, resourceId, detail, occurredAt,
                incidentUuid, fromStatus, toStatus, relatedIncidentUuid);
    }

    /**
     * Una copia del evento, con el mismo eventId, con el estado de origen y el de destino de un cambio de estado.
     */
    public AuditableAction withStatusChange(String fromStatus, String toStatus) {
        return new AuditableAction(eventId, actorId, action, resourceType, resourceId, detail, occurredAt,
                incidentUuid, fromStatus, toStatus, relatedIncidentUuid);
    }

    /**
     * Una copia del evento, con el mismo eventId, que dice cuál es la otra incidencia de una unión o una separación.
     */
    public AuditableAction withRelatedIncident(UUID relatedIncidentUuid) {
        if (relatedIncidentUuid == null) {
            throw new IllegalArgumentException("relatedIncidentUuid es obligatorio en withRelatedIncident");
        }
        return new AuditableAction(eventId, actorId, action, resourceType, resourceId, detail, occurredAt,
                incidentUuid, fromStatus, toStatus, relatedIncidentUuid);
    }

    private static void requireCode(String field, String value) {
        requireCode(field, value, MAX_CODE_LENGTH);
    }

    private static void requireCode(String field, String value, int maxLength) {
        if (value == null || value.length() > maxLength || !CODE.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " tiene que estar en MAYUSCULAS_SNAKE, con "
                    + maxLength + " caracteres como mucho: " + value);
        }
    }
}
