package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;

/**
 * Clave de idempotencia de cada evento (spec lifecycle/003, decision 6). Sale solo de campos del evento, asi que un
 * evento reenviado da siempre la misma clave. IncidentStatusChanged e InformationRequested no traen identificador
 * propio: la clave se deriva de la incidencia, el estado nuevo y el instante (occurredAt, con Instant.toString()).
 */
final class EventKeys {

    private EventKeys() {
    }

    static String of(IncidentStatusChanged event) {
        return "IncidentStatusChanged:" + event.incidentId() + ":" + event.toStatus() + ":" + event.occurredAt();
    }

    static String of(InformationRequested event) {
        return "InformationRequested:" + event.incidentId() + ":" + event.occurredAt();
    }

    static String of(CommentAdded event) {
        return "CommentAdded:" + event.commentId();
    }
}
