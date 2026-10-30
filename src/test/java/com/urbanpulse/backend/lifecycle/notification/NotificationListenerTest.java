package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Qué aviso crea cada evento y a quién (spec lifecycle/003, criterios 1 a 4). El listener no usa CurrentUserService:
 * ni siquiera lo recibe, así que no puede pedir el usuario actual fuera de una petición.
 */
@ExtendWith(MockitoExtension.class)
class NotificationListenerTest {

    private static final long CITIZEN = 8L;
    private static final long OPERATOR = 7L;
    private static final Instant OCCURRED_AT = Instant.parse("2026-10-29T10:00:00.123456Z");

    @Mock
    private IncidentService incidentService;

    @Mock
    private StatusChangeRepository statusChangeRepository;

    @Mock
    private NotificationRepository notificationRepository;

    private NotificationListener listener;

    @BeforeEach
    void setUp() {
        listener = new NotificationListener(incidentService, statusChangeRepository, notificationRepository);
    }

    @Test
    void onStatusChanged_byStaff_notifiesTheReporterWithTitleAndNewStatus() {
        // given (criterio 1)
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, OPERATOR,
                OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(CITIZEN);
        assertThat(created.getIncidentId()).isEqualTo(42L);
        assertThat(created.getMessage()).isEqualTo("Tu incidencia «Farola apagada» está validada.");
        assertThat(created.getEventKey())
                .isEqualTo("IncidentStatusChanged:42:VALIDATED:2026-10-29T10:00:00.123456Z");
        assertThat(created.getCreatedAt()).isEqualTo(OCCURRED_AT);
    }

    @Test
    void onStatusChanged_byTheReporterItself_notifiesNobody() {
        // given (criterio 2): el ciudadano reabre su propia incidencia
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, CITIZEN,
                OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onStatusChanged_bySystem_notifiesTheReporter() {
        // given (spec 006, decision 8): el cierre automatico no tiene actor, que nunca es el ciudadano
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, null,
                OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(CITIZEN);
        assertThat(created.getEventKey()).isEqualTo("IncidentStatusChanged:42:CLOSED:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void onInformationRequested_notifiesTheReporterWithTheReason() {
        // given (criterio 3)
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new InformationRequested(42L, OPERATOR, "Falta una foto de la farola", OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(CITIZEN);
        assertThat(created.getMessage())
                .isEqualTo("Te piden más información sobre tu incidencia «Farola apagada»: Falta una foto de la farola");
        assertThat(created.getEventKey()).isEqualTo("InformationRequested:42:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void onInformationRequested_byTheReporterItself_notifiesNobody() {
        // given: decisión 2 de la spec, para cualquier evento
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new InformationRequested(42L, CITIZEN, "Motivo", OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_byOwnerWithPendingRequest_notifiesTheOperatorWhoAsked() {
        // given (criterio 4): el último cambio anterior al comentario es una solicitud de información
        when(incidentService.findById(42L)).thenReturn(incident());
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.of(change(IncidentStatus.REPORTED, IncidentStatus.REPORTED)));

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(OPERATOR);
        assertThat(created.getIncidentId()).isEqualTo(42L);
        assertThat(created.getMessage())
                .isEqualTo("El ciudadano ha respondido a tu solicitud de información sobre la incidencia «Farola apagada».");
        assertThat(created.getEventKey()).isEqualTo("CommentAdded:9");
    }

    @Test
    void onCommentAdded_whenLastChangeIsNotARequest_notifiesNobody() {
        // given
        when(incidentService.findById(42L)).thenReturn(incident());
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.of(change(IncidentStatus.REPORTED, IncidentStatus.VALIDATED)));

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_withoutAnyPreviousChange_notifiesNobody() {
        // given
        when(incidentService.findById(42L)).thenReturn(incident());
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.empty());

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_byAnyoneButTheOwner_notifiesNobody() {
        // given (decisión 3): solo avisan los comentarios del dueño
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new CommentAdded(42L, 9L, OPERATOR, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
        verify(statusChangeRepository, never())
                .findFirstByIncidentIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(any(), any());
    }

    @Test
    void sameEventTwice_insertsWithTheSameKeyAndRecipient() {
        // given (criterio 5): un evento repetido produce la misma clave; la clave única evita el duplicado
        when(incidentService.findById(42L)).thenReturn(incident());
        IncidentStatusChanged event = new IncidentStatusChanged(42L, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, OPERATOR, OCCURRED_AT);

        // when
        listener.on(event);
        listener.on(event);

        // then
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(2)).insertIfAbsent(captor.capture());
        List<Notification> created = captor.getAllValues();
        assertThat(created).extracting(Notification::getEventKey).containsOnly(created.get(0).getEventKey());
        assertThat(created).extracting(Notification::getRecipientId).containsOnly(CITIZEN);
    }

    private Notification createdNotification() {
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).insertIfAbsent(captor.capture());
        return captor.getValue();
    }

    private static StatusChange change(IncidentStatus from, IncidentStatus to) {
        return StatusChange.record(42L, OPERATOR, from, to, "Motivo", Instant.parse("2026-10-29T09:00:00Z"));
    }

    private static IncidentResponse incident() {
        Instant now = Instant.parse("2026-10-29T09:00:00Z");
        return new IncidentResponse(42L, CITIZEN, "Farola apagada", null, null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.VALIDATED, null, now, now);
    }
}
