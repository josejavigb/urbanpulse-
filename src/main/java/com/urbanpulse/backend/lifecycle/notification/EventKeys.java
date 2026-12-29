package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;

/**
 * Clave de idempotencia de cada evento (spec lifecycle/003, decisión 6): identifica el evento para no duplicar avisos.
 * Sale solo de campos del evento, así que un evento reenviado da siempre la misma clave. IncidentStatusChanged e
 * InformationRequested no traen identificador propio: la clave se deriva de la incidencia, el estado nuevo y el
 * instante (occurredAt).
 */
final class EventKeys {

    private EventKeys() {
    }

    /** Clave única del aviso de un cambio de estado. */
    static String of(IncidentStatusChanged event) {
        return "IncidentStatusChanged:" + event.incidentId() + ":" + event.toStatus() + ":" + event.occurredAt();
    }

    /** Clave única del aviso de una solicitud de información. */
    static String of(InformationRequested event) {
        return "InformationRequested:" + event.incidentId() + ":" + event.occurredAt();
    }

    /** Clave única de los avisos de una asignación a un departamento (spec lifecycle/010). */
    static String of(IncidentAssigned event) {
        return "IncidentAssigned:" + event.incidentId() + ":" + event.departmentId() + ":" + event.occurredAt();
    }

    /**
     * Clave única del aviso de retirada (spec lifecycle/018, decisión 8): distinta de la de la asignación, para que el
     * técnico que también recibe el aviso de la asignación nueva tenga los dos.
     */
    static String of(AssignmentWithdrawn event) {
        return "AssignmentWithdrawn:" + event.incidentId() + ":" + event.occurredAt();
    }

    /** Clave única de los avisos al personal de una asignada que se rechaza (spec lifecycle/027). */
    static String of(AssignedIncidentRejected event) {
        return "AssignedIncidentRejected:" + event.incidentId() + ":" + event.occurredAt();
    }

    /** Clave única del aviso al operador de una devolución (spec lifecycle/027). */
    static String of(IncidentReturned event) {
        return "IncidentReturned:" + event.incidentId() + ":" + event.occurredAt();
    }

    /** Clave única del aviso de una separación: cada una crea una incidencia nueva (spec lifecycle/029). */
    static String of(IncidentReportSplit event) {
        return "IncidentReportSplit:" + event.newIncidentId();
    }

    /** Clave única del aviso de un comentario. */
    static String of(CommentAdded event) {
        return "CommentAdded:" + event.commentId();
    }

    /**
     * Clave única del aviso previo al cierre automático (spec lifecycle/017, decisión 8): el id del StatusChange a
     * RESOLVED, uno por resolución.
     */
    static String autoCloseWarning(Long resolvedChangeId) {
        return "AutoCloseWarning:" + resolvedChangeId;
    }
}
