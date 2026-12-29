package com.urbanpulse.backend.lifecycle.notification;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.incidents.CommentAdded;
import com.urbanpulse.backend.incidents.IncidentLockedException;
import com.urbanpulse.backend.incidents.IncidentReport;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.lifecycle.InformationRequested;
import com.urbanpulse.backend.lifecycle.domain.EmailStatus;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Qué aviso crea cada evento y a quién (spec lifecycle/003, criterios 1 a 4). El listener no usa CurrentUserService:
 * ni siquiera lo recibe, así que no puede pedir el usuario actual fuera de una petición.
 */
@ExtendWith(MockitoExtension.class)
class NotificationListenerTest {

    private static final long CITIZEN = 8L;
    private static final long OPERATOR = 7L;
    private static final IncidentReport REPORT = new IncidentReport(CITIZEN, 42L, "Farola apagada");
    private static final Instant OCCURRED_AT = Instant.parse("2026-10-29T10:00:00.123456Z");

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

    @Mock
    private UserDirectory userDirectory;

    private NotificationListener listener;

    @BeforeEach
    void setUp() {
        listener = new NotificationListener(incidentService, statusChangeRepository, notificationRepository,
                preferenceRepository, eventPublisher, userDirectory);
    }

    @Test
    void onStatusChanged_byStaff_notifiesTheReporterWithTitleAndNewStatus() {
        // given (criterio 1)
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));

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
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, CITIZEN,
                OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onStatusChanged_bySystem_notifiesTheReporter() {
        // given (spec 006, decisión 8): el cierre automático no tiene actor, que nunca es el ciudadano
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, null,
                OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(CITIZEN);
        assertThat(created.getEventKey()).isEqualTo("IncidentStatusChanged:42:CLOSED:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void onStatusChanged_bySystemWithSeveralReports_notifiesAll() {
        // given (spec 029, criterio 8): si se cierra por plazo, lo reciben los dos
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT, new IncidentReport(9L, 101L, "Sin luz")));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, null,
                OCCURRED_AT));

        // then
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(2)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId).containsExactly(CITIZEN, 9L);
    }

    @Test
    void onStatusChanged_withSeveralReports_notifiesEachReporterWithTheirOwnReport() {
        // given (spec 029, criterios 7 y 11): la persona 8 tiene dos reportes, y van por id
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT, new IncidentReport(9L, 101L, "Sin luz"),
                new IncidentReport(CITIZEN, 102L, "Sigue apagada")));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, OPERATOR,
                OCCURRED_AT));

        // then: con la misma clave, el segundo de la persona 8 no se guarda
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(3)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId, Notification::getIncidentId,
                Notification::getMessage).containsExactly(
                tuple(CITIZEN, 42L, "Tu incidencia «Farola apagada» está validada."),
                tuple(9L, 101L, "Tu incidencia «Sin luz» está validada."),
                tuple(CITIZEN, 102L, "Tu incidencia «Sigue apagada» está validada."));
        assertThat(captor.getAllValues()).extracting(Notification::getEventKey)
                .containsOnly("IncidentStatusChanged:42:VALIDATED:2026-10-29T10:00:00.123456Z");
    }

    @Test
    void onStatusChanged_byOneOfTheReporters_notifiesOnlyTheOthers() {
        // given (spec 029, criterio 8)
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT, new IncidentReport(9L, 101L, "Sin luz")));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.RESOLVED, IncidentStatus.REOPENED, 9L,
                OCCURRED_AT));

        // then
        assertThat(createdNotification().getRecipientId()).isEqualTo(CITIZEN);
    }

    @Test
    void onInformationRequested_notifiesTheReporterWithTheReason() {
        // given (criterio 3)
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));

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
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));

        // when
        listener.on(new InformationRequested(42L, CITIZEN, "Motivo", OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_byOwnerWithPendingRequest_notifiesTheOperatorWhoAsked() {
        // given (criterio 4): el último cambio anterior al comentario es una solicitud de información
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());
        when(userDirectory.roleOf(CITIZEN)).thenReturn(Optional.of(Role.CITIZEN));
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(42L,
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
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());
        when(userDirectory.roleOf(CITIZEN)).thenReturn(Optional.of(Role.CITIZEN));
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.of(change(IncidentStatus.REPORTED, IncidentStatus.VALIDATED)));

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_withoutAnyPreviousChange_notifiesNobody() {
        // given
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());
        when(userDirectory.roleOf(CITIZEN)).thenReturn(Optional.of(Role.CITIZEN));
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.empty());

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
    }

    @Test
    void onCommentAdded_byStaff_notifiesNobody() {
        // given (decisión 3): solo avisan los comentarios de un ciudadano
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());
        when(userDirectory.roleOf(OPERATOR)).thenReturn(Optional.of(Role.OPERATOR));

        // when
        listener.on(new CommentAdded(42L, 9L, OPERATOR, OCCURRED_AT));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
        verify(statusChangeRepository, never())
                .findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(any(), any());
    }

    @Test
    void onCommentAdded_readsIncidentWithRowLock() {
        // given (spec 008, criterio 1): la lectura con bloqueo espera a los cambios de estado en curso
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());

        // when
        listener.on(new CommentAdded(42L, 9L, OPERATOR, OCCURRED_AT));

        // then
        verify(incidentService).findByIdForUpdate(42L);
        verify(incidentService, never()).findById(any());
    }

    @Test
    void onCommentAdded_whenIncidentLocked_propagatesAndNotifiesNobody() {
        // given (spec 008, criterio 3): se agota la espera del bloqueo
        when(incidentService.findByIdForUpdate(42L)).thenThrow(new IncidentLockedException(42L));

        // when / then: la publicación queda incompleta y se reenvía al arrancar
        assertThatThrownBy(() -> listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT)))
                .isInstanceOf(IncidentLockedException.class);
        verifyNoInteractions(statusChangeRepository, notificationRepository);
    }

    @Test
    void sameEventTwice_insertsWithTheSameKeyAndRecipient() {
        // given (criterio 5): un evento repetido produce la misma clave; la clave única evita el duplicado
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));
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

    @Test
    void onStatusChanged_withEmailEnabled_storesPendingAndPublishesNotificationCreated() {
        // given (spec lifecycle/005, decisiones 2 y 3): el ciudadano quiere también el correo
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));
        givenEmailPreference(CITIZEN, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);
        Notification stored = mock(Notification.class);
        when(stored.getId()).thenReturn(55L);
        when(notificationRepository.findByEventKeyAndRecipientId(
                "IncidentStatusChanged:42:VALIDATED:2026-10-29T10:00:00.123456Z", CITIZEN)).thenReturn(Optional.of(stored));

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, OPERATOR,
                OCCURRED_AT));

        // then
        assertThat(createdNotification().getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        verify(eventPublisher).publishEvent(new NotificationCreated(55L));
    }

    @Test
    void onStatusChanged_withEmailEnabledButAlreadyStored_publishesNothing() {
        // given (criterio 4): el mismo evento otra vez; insertIfAbsent no inserta
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));
        givenEmailPreference(CITIZEN, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(0);

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, OPERATOR,
                OCCURRED_AT));

        // then
        verify(notificationRepository, never()).findByEventKeyAndRecipientId(any(), any());
        verifyNoInteractions(eventPublisher);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void onStatusChanged_withEmailDisabledOrNoPreference_storesNoEmailAndPublishesNothing(boolean hasRow) {
        // given (criterio 2): desactivada, o sin fila guardada
        when(incidentService.reportsOf(42L)).thenReturn(List.of(REPORT));
        if (hasRow) {
            givenEmailPreference(CITIZEN, false);
        } else {
            when(preferenceRepository.findByUserId(CITIZEN)).thenReturn(Optional.empty());
        }
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);

        // when
        listener.on(new IncidentStatusChanged(42L, IncidentStatus.REPORTED, IncidentStatus.VALIDATED, OPERATOR,
                OCCURRED_AT));

        // then
        assertThat(createdNotification().getEmailStatus()).isNull();
        verify(notificationRepository, never()).findByEventKeyAndRecipientId(any(), any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onCommentAdded_withOperatorEmailEnabled_storesPendingAndPublishes() {
        // given: la preferencia vale para cualquier destinatario, también el operador que pidió información
        when(incidentService.findByIdForUpdate(42L)).thenReturn(incident());
        when(userDirectory.roleOf(CITIZEN)).thenReturn(Optional.of(Role.CITIZEN));
        when(statusChangeRepository.findFirstByIncidentIdAndCreatedAtLessThanEqualOrderByCreatedAtDescIdDesc(42L,
                OCCURRED_AT)).thenReturn(Optional.of(change(IncidentStatus.REPORTED, IncidentStatus.REPORTED)));
        givenEmailPreference(OPERATOR, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);
        Notification stored = mock(Notification.class);
        when(stored.getId()).thenReturn(56L);
        when(notificationRepository.findByEventKeyAndRecipientId("CommentAdded:9", OPERATOR))
                .thenReturn(Optional.of(stored));

        // when
        listener.on(new CommentAdded(42L, 9L, CITIZEN, OCCURRED_AT));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(OPERATOR);
        assertThat(created.getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        verify(eventPublisher).publishEvent(new NotificationCreated(56L));
    }

    @Test
    void onIncidentAssigned_notifiesEachTechnicianOfTheDepartmentAndNobodyElse() {
        // given (spec 010, criterio 12): el departamento 3 tiene tres técnicos
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of(21L, 22L, 23L));

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // then
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(3)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId)
                .containsExactlyInAnyOrder(21L, 22L, 23L);
        assertThat(captor.getAllValues()).allSatisfy(notification -> {
            assertThat(notification.getIncidentId()).isEqualTo(42L);
            assertThat(notification.getMessage())
                    .isEqualTo("Nueva incidencia asignada a tu departamento: «Farola apagada»");
            assertThat(notification.getEventKey()).isEqualTo("IncidentAssigned:42:3:2026-10-29T10:00:00.123456Z");
            assertThat(notification.getCreatedAt()).isEqualTo(OCCURRED_AT);
        });
    }

    @Test
    void onIncidentAssigned_technicianWithEmail_queuesTheEmail() {
        // given (spec 010, criterio 14)
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of(21L));
        givenEmailPreference(21L, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);
        Notification stored = mock(Notification.class);
        when(stored.getId()).thenReturn(57L);
        when(notificationRepository.findByEventKeyAndRecipientId("IncidentAssigned:42:3:2026-10-29T10:00:00.123456Z",
                21L)).thenReturn(Optional.of(stored));

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // then
        assertThat(createdNotification().getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        verify(eventPublisher).publishEvent(new NotificationCreated(57L));
    }

    @Test
    void onIncidentAssigned_technicianWithoutEmail_onlyInApp() {
        // given (spec 010, criterio 14)
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of(21L));
        givenEmailPreference(21L, false);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // then
        assertThat(createdNotification().getEmailStatus()).isNull();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onIncidentAssigned_departmentWithoutTechnicians_createsNothing() {
        // given (spec 010, criterio 15): sin técnicos, o de baja (identity da un conjunto vacío)
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of());

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // then
        verify(notificationRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onIncidentAssigned_whenDirectoryFails_throwsAndCreatesNothing() {
        // given (spec 010, criterio 17)
        when(incidentService.findById(42L)).thenReturn(incident());
        IllegalStateException failure = new IllegalStateException("identity no responde");
        when(userDirectory.technicianIdsIn(3L)).thenThrow(failure);

        // when / then
        assertThatThrownBy(() -> listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null))).isSameAs(failure);
        verify(notificationRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(eventPublisher);
    }

    // --- Técnico o equipo designado (spec lifecycle/015) ---

    @Test
    void onAssigned_withTechnician_notifiesOnlyHimWithoutQueryingDepartment() {
        // given (criterio 19)
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, 21L, null));

        // then
        Notification created = createdNotification();
        assertThat(created.getRecipientId()).isEqualTo(21L);
        assertThat(created.getMessage()).isEqualTo("Se te ha asignado la incidencia: «Farola apagada»");
        assertThat(created.getEventKey()).isEqualTo("IncidentAssigned:42:3:2026-10-29T10:00:00.123456Z");
        verify(userDirectory, never()).technicianIdsIn(any());
        verify(userDirectory, never()).memberIdsOf(any());
    }

    @Test
    void onAssigned_withoutDesignation_notifiesDepartment() {
        // given (criterio 20)
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of(21L, 22L));

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, null));

        // then
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(2)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId).containsExactlyInAnyOrder(21L, 22L);
        verify(userDirectory, never()).memberIdsOf(any());
    }

    @Test
    void onAssigned_withTeam_notifiesEachMember() {
        // given (parte B)
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.memberIdsOf(5L)).thenReturn(Set.of(21L, 22L));

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, 5L));

        // then
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(2)).insertIfAbsent(captor.capture());
        assertThat(captor.getAllValues()).extracting(Notification::getRecipientId).containsExactlyInAnyOrder(21L, 22L);
        assertThat(captor.getAllValues()).allSatisfy(notification -> {
            assertThat(notification.getMessage()).isEqualTo("Nueva incidencia asignada a tu equipo: «Farola apagada»");
            assertThat(notification.getEventKey()).isEqualTo("IncidentAssigned:42:3:2026-10-29T10:00:00.123456Z");
        });
        verify(userDirectory, never()).technicianIdsIn(any());
    }

    @Test
    void onAssigned_withInactiveOrEmptyTeam_notifiesNobody() {
        // given (parte B): identity da vacío si el equipo está de baja o no tiene miembros
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.memberIdsOf(5L)).thenReturn(Set.of());

        // when
        listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, 5L));

        // then: el evento se da por procesado, sin avisos
        verify(notificationRepository, never()).insertIfAbsent(any());
        verify(userDirectory, never()).technicianIdsIn(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onAssigned_whenMembersLookupFails_throws() {
        // given (parte B): sin aviso parcial, para que se reintente
        when(incidentService.findById(42L)).thenReturn(incident());
        IllegalStateException failure = new IllegalStateException("identity no responde");
        when(userDirectory.memberIdsOf(5L)).thenThrow(failure);

        // when / then
        assertThatThrownBy(() -> listener.on(new IncidentAssigned(42L, 3L, OCCURRED_AT, null, 5L))).isSameAs(failure);
        verify(notificationRepository, never()).insertIfAbsent(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onIncidentAssigned_reassignedFromAToB_asksOnlyForTheTechniciansOfB() {
        // given (spec 010, criterio 16): el evento de la reasignación solo lleva el departamento nuevo, el 4
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.technicianIdsIn(4L)).thenReturn(Set.of(24L));

        // when
        listener.on(new IncidentAssigned(42L, 4L, OCCURRED_AT, null, null));

        // then
        assertThat(createdNotification().getRecipientId()).isEqualTo(24L);
        verify(userDirectory, never()).technicianIdsIn(3L);
    }

    @Test
    void onAssignmentWithdrawn_notifiesThePreviousTechnicianWithItsOwnKey() {
        // given (spec 018, criterio 15)
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new AssignmentWithdrawn(42L, 9L, OCCURRED_AT));

        // then
        Notification notification = createdNotification();
        assertThat(notification.getRecipientId()).isEqualTo(9L);
        assertThat(notification.getIncidentId()).isEqualTo(42L);
        assertThat(notification.getMessage())
                .isEqualTo("Se te ha retirado la incidencia «Farola apagada»: ya no la tienes asignada");
        assertThat(notification.getEventKey()).isEqualTo("AssignmentWithdrawn:42:2026-10-29T10:00:00.123456Z");
        assertThat(notification.getCreatedAt()).isEqualTo(OCCURRED_AT);
        verifyNoInteractions(userDirectory);
    }

    @Test
    void onAssignmentWithdrawn_withEmail_queuesTheEmail() {
        // given (spec 018, criterio 15)
        when(incidentService.findById(42L)).thenReturn(incident());
        givenEmailPreference(9L, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(1);
        Notification stored = mock(Notification.class);
        when(stored.getId()).thenReturn(58L);
        when(notificationRepository.findByEventKeyAndRecipientId("AssignmentWithdrawn:42:2026-10-29T10:00:00.123456Z",
                9L)).thenReturn(Optional.of(stored));

        // when
        listener.on(new AssignmentWithdrawn(42L, 9L, OCCURRED_AT));

        // then
        assertThat(createdNotification().getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        verify(eventPublisher).publishEvent(new NotificationCreated(58L));
    }

    @Test
    void onAssignmentWithdrawn_alreadyStored_publishesNothing() {
        // given (spec 018, criterio 16): el evento llega por segunda vez
        when(incidentService.findById(42L)).thenReturn(incident());
        givenEmailPreference(9L, true);
        when(notificationRepository.insertIfAbsent(any())).thenReturn(0);

        // when
        listener.on(new AssignmentWithdrawn(42L, 9L, OCCURRED_AT));

        // then
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void onAssignedIncidentRejected_notifiesTheSameWhoWereToldOfTheAssignment() {
        // given (spec lifecycle/027, criterio 5): técnico elegido, equipo y departamento
        when(incidentService.findById(42L)).thenReturn(incident());
        when(userDirectory.memberIdsOf(5L)).thenReturn(Set.of(9L, 10L));
        when(userDirectory.technicianIdsIn(3L)).thenReturn(Set.of(9L, 10L, 11L));

        // when / then
        assertThat(recipientsOf(new AssignedIncidentRejected(42L, 3L, 9L, null, OCCURRED_AT))).containsExactly(9L);
        assertThat(recipientsOf(new AssignedIncidentRejected(42L, 3L, null, 5L, OCCURRED_AT)))
                .containsExactlyInAnyOrder(9L, 10L);
        assertThat(recipientsOf(new AssignedIncidentRejected(42L, 3L, null, null, OCCURRED_AT)))
                .containsExactlyInAnyOrder(9L, 10L, 11L);
    }

    @Test
    void onAssignedIncidentRejected_saysItWithoutTheReason() {
        // given
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new AssignedIncidentRejected(42L, 3L, 9L, null, OCCURRED_AT));

        // then
        Notification notification = createdNotification();
        assertThat(notification.getMessage())
                .isEqualTo("Se ha rechazado la incidencia «Farola apagada», que tenías asignada");
        assertThat(notification.getEventKey()).isEqualTo("AssignedIncidentRejected:42:2026-10-29T10:00:00.123456Z");
        assertThat(notification.getCreatedAt()).isEqualTo(OCCURRED_AT);
    }

    @Test
    void onIncidentReportSplit_notifiesWhoReportedItWithTheLinkToTheReport() {
        // given (spec 029, criterio 14): el reporte 41 pasa a la incidencia 42
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentReportSplit(41L, UUID.randomUUID(), 42L, UUID.randomUUID(), 41L, CITIZEN, OPERATOR,
                OCCURRED_AT));

        // then
        Notification notification = createdNotification();
        assertThat(notification.getRecipientId()).isEqualTo(CITIZEN);
        assertThat(notification.getIncidentId()).isEqualTo(41L);
        assertThat(notification.getMessage()).isEqualTo(NotificationMessages.reportSplit("Farola apagada"));
        assertThat(notification.getEventKey()).isEqualTo("IncidentReportSplit:42");
        assertThat(notification.getCreatedAt()).isEqualTo(OCCURRED_AT);
    }

    @Test
    void onIncidentReturned_notifiesOnlyWhoAssignedItWithoutTheReason() {
        // given (spec lifecycle/027, criterio 10)
        when(incidentService.findById(42L)).thenReturn(incident());

        // when
        listener.on(new IncidentReturned(42L, OPERATOR, OCCURRED_AT));

        // then
        Notification notification = createdNotification();
        assertThat(notification.getRecipientId()).isEqualTo(OPERATOR);
        assertThat(notification.getMessage())
                .isEqualTo("El técnico ha devuelto la incidencia «Farola apagada», que habías asignado");
        assertThat(notification.getEventKey()).isEqualTo("IncidentReturned:42:2026-10-29T10:00:00.123456Z");
        verifyNoInteractions(userDirectory);
    }

    private List<Long> recipientsOf(AssignedIncidentRejected event) {
        clearInvocations(notificationRepository);
        listener.on(event);
        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, atLeastOnce()).insertIfAbsent(captor.capture());
        return captor.getAllValues().stream().map(Notification::getRecipientId).toList();
    }

    private void givenEmailPreference(long userId, boolean emailEnabled) {
        NotificationPreference preference = mock(NotificationPreference.class);
        when(preference.isEmailEnabled()).thenReturn(emailEnabled);
        when(preferenceRepository.findByUserId(userId)).thenReturn(Optional.of(preference));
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
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), CITIZEN, "Farola apagada", null, null, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.VALIDATED, null, now, now);
    }
}
