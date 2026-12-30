package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.IncidentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Cada estado tiene su plantilla (spec lifecycle/003, decisión 4): si IncidentStatus gana un valor sin plantilla,
 * el aviso de ese cambio de estado fallaría dentro del listener, en otro hilo y sin que nadie lo vea.
 */
class NotificationMessagesTest {

    @ParameterizedTest(name = "{0}")
    @EnumSource(IncidentStatus.class)
    void statusChanged_forEveryStatus_buildsAMessageWithTheTitle(IncidentStatus status) {
        // when / then
        assertThatCode(() -> NotificationMessages.statusChanged("Farola apagada", status)).doesNotThrowAnyException();
        assertThat(NotificationMessages.statusChanged("Farola apagada", status))
                .startsWith("Tu incidencia «Farola apagada» está ")
                .endsWith(".")
                .doesNotContain(status.name());
    }

    @Test
    void assignedToDepartment_includesTheTitle() {
        // when / then (spec lifecycle/010)
        assertThat(NotificationMessages.assignedToDepartment("Farola apagada"))
                .isEqualTo("Nueva incidencia asignada a tu departamento: «Farola apagada»");
    }

    @Test
    void autoCloseWarning_withSeveralDays_saysWhenAndThatItCanBeConfirmedOrReopened() {
        // when / then (spec lifecycle/017, decisión 8 y criterio 15): con :confirm (spec 016) ya se puede confirmar
        assertThat(NotificationMessages.autoCloseWarning("Farola apagada", 2))
                .isEqualTo("Tu incidencia «Farola apagada» se cerrará automáticamente dentro de 2 días. "
                        + "Si quieres, confírmala o reábrela antes.");
    }

    @Test
    void autoCloseWarning_withOneDay_usesTheSingular() {
        // when / then (spec lifecycle/017, decisión 8)
        assertThat(NotificationMessages.autoCloseWarning("Farola apagada", 1))
                .isEqualTo("Tu incidencia «Farola apagada» se cerrará automáticamente dentro de 1 día. "
                        + "Si quieres, confírmala o reábrela antes.");
    }

    @Test
    void assignedToYou_includesTheTitle() {
        // when / then (spec lifecycle/015, criterio 19)
        assertThat(NotificationMessages.assignedToYou("Farola apagada"))
                .isEqualTo("Se te ha asignado la incidencia: «Farola apagada»");
    }

    @Test
    void withdrawn_includesTheTitle() {
        // when / then (spec lifecycle/018, decisión 8)
        assertThat(NotificationMessages.withdrawn("Farola apagada"))
                .isEqualTo("Se te ha retirado la incidencia «Farola apagada»: ya no la tienes asignada");
    }

    @Test
    void assignedIncidentRejected_includesTheTitle() {
        // when / then (spec lifecycle/027)
        assertThat(NotificationMessages.assignedIncidentRejected("Farola apagada"))
                .isEqualTo("Se ha rechazado la incidencia «Farola apagada», que tenías asignada");
    }

    @Test
    void returned_includesTheTitle() {
        // when / then (spec lifecycle/027)
        assertThat(NotificationMessages.returned("Farola apagada"))
                .isEqualTo("El técnico ha devuelto la incidencia «Farola apagada», que habías asignado");
    }

    @Test
    void reportSplit_includesTheTitle() {
        // when / then (spec lifecycle/029)
        assertThat(NotificationMessages.reportSplit("Farola apagada")).isEqualTo("Tu incidencia «Farola apagada» se "
                + "tramita ahora por separado y vuelve a estar registrada. La revisaremos de nuevo.");
    }

    @Test
    void assignedToTeam_includesTheTitle() {
        // when / then (spec lifecycle/015, parte B)
        assertThat(NotificationMessages.assignedToTeam("Farola apagada"))
                .isEqualTo("Nueva incidencia asignada a tu equipo: «Farola apagada»");
    }
}
