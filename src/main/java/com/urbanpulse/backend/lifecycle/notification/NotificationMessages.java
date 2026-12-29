package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.IncidentStatus;

/**
 * Textos de los avisos, en español y ya redactados al guardarse (spec lifecycle/003, decisión 4).
 */
final class NotificationMessages {

    private NotificationMessages() {
    }

    /** Texto del aviso de un cambio de estado. */
    static String statusChanged(String title, IncidentStatus status) {
        return "Tu incidencia «" + title + "» está " + label(status) + ".";
    }

    /** Texto del aviso de una solicitud de información, con el motivo. */
    static String informationRequested(String title, String reason) {
        return "Te piden más información sobre tu incidencia «" + title + "»: " + reason;
    }

    /** Texto del aviso de la respuesta del ciudadano a una solicitud de información. */
    static String citizenReplied(String title) {
        return "El ciudadano ha respondido a tu solicitud de información sobre la incidencia «" + title + "».";
    }

    /** Texto del aviso a los técnicos de una incidencia asignada a su departamento (spec lifecycle/010). */
    static String assignedToDepartment(String title) {
        return "Nueva incidencia asignada a tu departamento: «" + title + "»";
    }

    /**
     * Texto del aviso previo al cierre automático (spec lifecycle/017, decisión 8): los días que faltan y las dos
     * salidas del ciudadano, confirmarla (:confirm, spec 016) o reabrirla.
     */
    static String autoCloseWarning(String title, long daysLeft) {
        String days = daysLeft == 1 ? "1 día" : daysLeft + " días";
        return "Tu incidencia «" + title + "» se cerrará automáticamente dentro de " + days
                + ". Si quieres, confírmala o reábrela antes.";
    }

    /** Al técnico designado al asignar (spec lifecycle/015, criterio 19). */
    static String assignedToYou(String title) {
        return "Se te ha asignado la incidencia: «" + title + "»";
    }

    /** A cada miembro del equipo designado al asignar (spec lifecycle/015, parte B). */
    static String assignedToTeam(String title) {
        return "Nueva incidencia asignada a tu equipo: «" + title + "»";
    }

    /** Al técnico que había empezado la incidencia cuando se la reasignan (spec lifecycle/018, decisión 8). */
    static String withdrawn(String title) {
        return "Se te ha retirado la incidencia «" + title + "»: ya no la tienes asignada";
    }

    /** A quien tenía asignada una incidencia que se rechaza, sin el motivo (spec lifecycle/027). */
    static String assignedIncidentRejected(String title) {
        return "Se ha rechazado la incidencia «" + title + "», que tenías asignada";
    }

    /** Al operador que asignó una incidencia que el técnico devuelve, sin el motivo (spec lifecycle/027). */
    static String returned(String title) {
        return "El técnico ha devuelto la incidencia «" + title + "», que habías asignado";
    }

    /** A quien reportó una incidencia que se separa de otra (spec lifecycle/029). */
    static String reportSplit(String title) {
        return "Tu incidencia «" + title + "» se tramita ahora por separado y vuelve a estar registrada. "
                + "La revisaremos de nuevo.";
    }

    /** Nombre en español del estado, para el texto del aviso. */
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
