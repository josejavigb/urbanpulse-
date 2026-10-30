package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.IncidentStatus;

/**
 * Plantillas fijas en espanol de los avisos (spec lifecycle/003, decision 4): el mensaje se guarda ya redactado y el
 * frontend solo lo muestra. Con un titulo de hasta 200 caracteres y un motivo de hasta 2000, cabe en message (2400).
 */
final class NotificationMessages {

    private NotificationMessages() {
    }

    static String statusChanged(String title, IncidentStatus status) {
        return "Tu incidencia «" + title + "» está " + label(status) + ".";
    }

    static String informationRequested(String title, String reason) {
        return "Te piden más información sobre tu incidencia «" + title + "»: " + reason;
    }

    static String citizenReplied(String title) {
        return "El ciudadano ha respondido a tu solicitud de información sobre la incidencia «" + title + "».";
    }

    private static String label(IncidentStatus status) {
        return switch (status) {
            case REPORTED -> "registrada";
            case VALIDATED -> "validada";
            case REJECTED -> "rechazada";
            case ASSIGNED -> "asignada";
            case IN_PROGRESS -> "en curso";
            case RESOLVED -> "resuelta";
            case REOPENED -> "reabierta";
            case CLOSED -> "cerrada";
        };
    }
}
