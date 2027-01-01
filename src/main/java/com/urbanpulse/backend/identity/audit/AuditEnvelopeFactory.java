package com.urbanpulse.backend.identity.audit;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.delivery.EventEnvelope;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Construye el sobre que se envía al servicio de auditoría a partir de un AuditableAction (spec lifecycle/022).
 */
@Component
class AuditEnvelopeFactory {

    private static final int VERSION = 1;
    private static final String UNKNOWN_ROLE = "UNKNOWN";
    private static final String INCIDENT_RESOURCE = "INCIDENT";

    private final UserDirectory userDirectory;

    AuditEnvelopeFactory(UserDirectory userDirectory) {
        this.userDirectory = userDirectory;
    }

    EventEnvelope toEnvelope(AuditableAction event) {
        // Microsegundos, como en audit_logs, para que los dos registros se puedan comparar
        return new EventEnvelope(event.eventId(), event.action(), VERSION,
                event.occurredAt().truncatedTo(ChronoUnit.MICROS), event.incidentUuid(), actorOf(event.actorId()),
                dataOf(event));
    }

    private EventEnvelope.Actor actorOf(Long actorId) {
        if (actorId == null) {
            return null;
        }
        Optional<Role> role = userDirectory.roleOf(actorId);
        if (role.isEmpty()) {
            return new EventEnvelope.Actor(actorId, UNKNOWN_ROLE, null);
        }
        // Del ciudadano solo sale el id (RQ-6): su nombre ni se consulta
        String name = role.get() == Role.CITIZEN ? null : userDirectory.nameOf(actorId).orElse(null);
        return new EventEnvelope.Actor(actorId, role.get().name(), name);
    }

    private static Map<String, Object> dataOf(AuditableAction event) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "fromStatus", event.fromStatus());
        putIfPresent(data, "toStatus", event.toStatus());
        putIfPresent(data, "relatedIncidentUuid", event.relatedIncidentUuid());
        putIfPresent(data, "detail", event.detail());
        if (event.incidentUuid() == null) {
            data.put("resourceType", event.resourceType());
            // El id numérico de una incidencia no sale del monolito (ADR-0023)
            if (!INCIDENT_RESOURCE.equals(event.resourceType())) {
                putIfPresent(data, "resourceId", event.resourceId());
            }
        }
        return data;
    }

    private static void putIfPresent(Map<String, Object> data, String key, Object value) {
        if (value != null) {
            data.put(key, value);
        }
    }
}
