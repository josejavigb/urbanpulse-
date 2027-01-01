package com.urbanpulse.backend.lifecycle.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.incidents.IncidentReport;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.lifecycle.domain.EmailStatus;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;

/**
 * Aviso al ciudadano antes del cierre automático (spec lifecycle/017, decisión 8, criterios 15, 16 y 20): el mismo
 * camino que el resto de avisos, con la clave del StatusChange a RESOLVED.
 */
@ExtendWith(MockitoExtension.class)
class AutoCloseWarningsTest {

    private static final Long REPORTER = 5L;
    private static final Long INCIDENT = 42L;
    private static final Long RESOLVED_CHANGE = 77L;
    private static final Instant NOW = Instant.parse("2026-12-11T03:00:00Z");

    @Mock
    private IncidentService incidentService;

    @Mock
    private StatusChangeRepository statusChangeRepository;

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationPreferenceRepository preferenceRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private AutoCloseWarnings warnings;

    @BeforeEach
    void setUp() {
        warnings = new AutoCloseWarnings(incidentService, statusChangeRepository, notificationRepository, preferenceRepository,
                eventPublisher);
    }

    @Test
    void warn_withoutEmail_storesTheWarningInTheAppWithTheResolutionKey() {
        // given
        givenLastChange(RESOLVED_CHANGE);
        givenReports(new IncidentReport(REPORTER, INCIDENT, "Farola apagada"));
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);

        // when
        boolean inserted = warnings.warn(INCIDENT, RESOLVED_CHANGE, 2, NOW);

        // then (criterio 15)
        assertThat(inserted).isTrue();
        Notification stored = inserted();
        assertThat(stored.getRecipientId()).isEqualTo(REPORTER);
        assertThat(stored.getIncidentId()).isEqualTo(INCIDENT);
        assertThat(stored.getEventKey()).isEqualTo("AutoCloseWarning:" + RESOLVED_CHANGE);
        assertThat(stored.getMessage()).isEqualTo(NotificationMessages.autoCloseWarning("Farola apagada", 2));
        assertThat(stored.getCreatedAt()).isEqualTo(NOW);
        assertThat(stored.getEmailStatus()).isNull();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void warn_withEmailEnabled_storesPendingAndPublishesNotificationCreated() {
        // given (criterio 20)
        givenLastChange(RESOLVED_CHANGE);
        givenReports(new IncidentReport(REPORTER, INCIDENT, "Farola apagada"));
        NotificationPreference preference = mock(NotificationPreference.class);
        when(preference.isEmailEnabled()).thenReturn(true);
        when(preferenceRepository.findByUserId(REPORTER)).thenReturn(Optional.of(preference));
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);
        Notification stored = mock(Notification.class);
        when(stored.getId()).thenReturn(900L);
        when(notificationRepository.findByEventKeyAndRecipientId("AutoCloseWarning:" + RESOLVED_CHANGE, REPORTER))
                .thenReturn(Optional.of(stored));

        // when
        warnings.warn(INCIDENT, RESOLVED_CHANGE, 1, NOW);

        // then
        assertThat(inserted().getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        verify(eventPublisher).publishEvent(new NotificationCreated(900L));
    }

    @Test
    void warn_alreadyStored_publishesNothing() {
        // given (criterio 16): la segunda ejecución, u otra instancia, no inserta y no envía otro correo
        givenLastChange(RESOLVED_CHANGE);
        givenReports(new IncidentReport(REPORTER, INCIDENT, "Farola apagada"));
        NotificationPreference preference = mock(NotificationPreference.class);
        when(preference.isEmailEnabled()).thenReturn(true);
        when(preferenceRepository.findByUserId(REPORTER)).thenReturn(Optional.of(preference));
        when(notificationRepository.insertIfAbsent(any())).thenReturn(0);

        // when
        boolean inserted = warnings.warn(INCIDENT, RESOLVED_CHANGE, 2, NOW);

        // then
        assertThat(inserted).isFalse();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    @Tag("regression")
    void warn_whenTheResolutionIsNoLongerTheLastChange_storesNothing() {
        // given (decisión 8): se reabrió o se confirmó después de que la tarea leyera el RESOLVED
        givenLastChange(RESOLVED_CHANGE + 1);

        // when
        boolean inserted = warnings.warn(INCIDENT, RESOLVED_CHANGE, 2, NOW);

        // then
        assertThat(inserted).isFalse();
        verifyNoInteractions(notificationRepository, eventPublisher);
    }

    @Test
    void warn_withSeveralReporters_warnsEachWithTheirReportAndIsTrueIfAnyIsNew() {
        // given (spec 029, criterio 10): el primero ya lo tenía; el segundo se unió después
        givenLastChange(RESOLVED_CHANGE);
        givenReports(new IncidentReport(REPORTER, INCIDENT, "Farola apagada"), new IncidentReport(9L, 101L, "Sin luz"));
        when(notificationRepository.insertIfAbsent(any())).thenReturn(0, 1);

        // when
        boolean created = warnings.warn(INCIDENT, RESOLVED_CHANGE, 2, NOW);

        // then
        assertThat(created).isTrue();
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(2)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId, Notification::getIncidentId,
                Notification::getMessage).containsExactly(
                tuple(REPORTER, INCIDENT, NotificationMessages.autoCloseWarning("Farola apagada", 2)),
                tuple(9L, 101L, NotificationMessages.autoCloseWarning("Sin luz", 2)));
    }

    private void givenReports(IncidentReport... reports) {
        when(incidentService.reportsOf(INCIDENT)).thenReturn(List.of(reports));
    }

    private void givenLastChange(Long changeId) {
        StatusChange last = mock(StatusChange.class);
        when(last.getId()).thenReturn(changeId);
        when(statusChangeRepository.findByIncidentIdOrderByCreatedAtDescIdDesc(INCIDENT, Limit.of(1)))
                .thenReturn(List.of(last));
    }

    private Notification inserted() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).insertIfAbsent(captor.capture());
        return captor.getValue();
    }
}
