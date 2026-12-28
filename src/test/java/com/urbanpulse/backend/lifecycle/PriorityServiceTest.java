package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UserDirectory;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotAcceptingPriorityException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentPriorityChange;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.PriorityUnchangedException;
import com.urbanpulse.backend.lifecycle.domain.PriorityChange;
import com.urbanpulse.backend.lifecycle.domain.PriorityChangeRepository;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestion;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestionRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.DomainException;
import com.urbanpulse.backend.shared.PageCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PriorityServiceTest {

    private static final Long OPERATOR_ID = 7L;
    private static final String REASON = "Afecta al tráfico";
    private static final Long CATEGORY_ID = 3L;

    @Mock
    private IncidentService incidentService;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private PriorityChangeRepository repository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private PrioritySuggestionRepository suggestions;

    @Mock
    private UserDirectory userDirectory;

    private PriorityService service;

    @BeforeEach
    void setUp() {
        service = new PriorityService(incidentService, currentUserService, repository, suggestions, eventPublisher,
                userDirectory);
        when(currentUserService.currentUserId()).thenReturn(OPERATOR_ID);
        when(repository.save(any(PriorityChange.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void setPriority_withoutPreviousPriority_savesChangeThenAuditsIt() {
        // given (criterios 1 y 9)
        givenChange(null, IncidentPriority.HIGH);

        // when
        IncidentResponse response = service.setPriority(42L, IncidentPriority.HIGH, REASON, null);

        // then
        PriorityChange saved = savedChange();
        assertThat(saved.getIncidentId()).isEqualTo(42L);
        assertThat(saved.getActorId()).isEqualTo(OPERATOR_ID);
        assertThat(saved.getOldPriority()).isNull();
        assertThat(saved.getNewPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(saved.getReason()).isEqualTo(REASON);
        // la auditoría se publica después de guardar el cambio (decisión 9)
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(PriorityChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("INCIDENT_PRIORITY_CHANGED");
        assertThat(audit.resourceType()).isEqualTo("INCIDENT");
        assertThat(audit.resourceId()).isEqualTo(42L);
        assertThat(audit.actorId()).isEqualTo(OPERATOR_ID);
        assertThat(audit.incidentUuid()).isEqualTo(UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"));
        assertThat(audit.fromStatus()).isNull();
        assertThat(audit.toStatus()).isNull();
        assertThat(audit.detail()).isEqualTo("sin prioridad → HIGH");
        assertThat(audit.occurredAt()).isEqualTo(saved.getCreatedAt());
        assertThat(response.priority()).isEqualTo(IncidentPriority.HIGH);
    }

    @Test
    void setPriority_withoutPreviousPriority_publishesPriorityChangedAfterTheAudit() {
        // given (spec 011, criterio 1)
        givenChange(null, IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, null);

        // then: guardar → auditoría → evento (decisión 1 del plan)
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(PriorityChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        order.verify(eventPublisher).publishEvent(any(IncidentPriorityChanged.class));
        PriorityChange saved = savedChange();
        assertThat(publishedPriorityChanged()).isEqualTo(new IncidentPriorityChanged(42L, null,
                IncidentPriority.HIGH, OPERATOR_ID, saved.getCreatedAt()));
    }

    @Test
    void setPriority_fromMediumToUrgent_publishesBothPriorities() {
        // given (spec 011, criterio 2)
        givenChange(IncidentPriority.MEDIUM, IncidentPriority.URGENT);

        // when
        service.setPriority(42L, IncidentPriority.URGENT, REASON, null);

        // then
        IncidentPriorityChanged event = publishedPriorityChanged();
        assertThat(event.oldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(event.newPriority()).isEqualTo(IncidentPriority.URGENT);
    }

    @Test
    void setPriority_publishesTheEventWithTheSameActorAndInstantAsTheAudit() {
        // given (spec 011, criterio 6)
        givenChange(IncidentPriority.LOW, IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, null);

        // then
        AuditableAction audit = publishedAudit();
        IncidentPriorityChanged event = publishedPriorityChanged();
        assertThat(event.actorId()).isEqualTo(audit.actorId());
        assertThat(event.occurredAt()).isEqualTo(audit.occurredAt());
    }

    @Test
    void setPriority_fromMediumToUrgent_recordsBothAndAuditsTheChange() {
        // given (criterio 2)
        givenChange(IncidentPriority.MEDIUM, IncidentPriority.URGENT);

        // when
        service.setPriority(42L, IncidentPriority.URGENT, REASON, null);

        // then
        assertThat(savedChange().getOldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(publishedAudit().detail()).isEqualTo("MEDIUM → URGENT");
    }

    @Test
    void setPriority_withTheRole_checksItBeforeChangingThePriority() {
        // given (criterio 6, decisión 10)
        givenChange(null, IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, null);

        // then
        InOrder order = inOrder(currentUserService, incidentService);
        order.verify(currentUserService).requireAnyRole(Role.OPERATOR);
        order.verify(incidentService).changePriority(42L, IncidentPriority.HIGH);
    }

    static Stream<Arguments> roleErrors() {
        return Stream.of(Arguments.of(new UnauthenticatedException()), Arguments.of(new ForbiddenException()));
    }

    @ParameterizedTest
    @MethodSource("roleErrors")
    void setPriority_withoutSessionOrRole_propagatesAndTouchesNothing(DomainException error) {
        // given (criterio 6)
        doThrow(error).when(currentUserService).requireAnyRole(Role.OPERATOR);

        // when / then
        assertThat(catchThrowable(() -> service.setPriority(42L, IncidentPriority.HIGH, REASON, null))).isSameAs(error);
        verifyNoInteractions(incidentService, repository, eventPublisher);
        // spec 011, criterio 4: ni auditoría ni IncidentPriorityChanged
        verify(eventPublisher, never()).publishEvent(any(IncidentPriorityChanged.class));
    }

    static Stream<Arguments> rejectedChanges() {
        return Stream.of(
                Arguments.of(new IncidentNotFoundException(42L)),
                Arguments.of(new PriorityUnchangedException(IncidentPriority.HIGH)),
                Arguments.of(new IncidentNotAcceptingPriorityException(42L, IncidentStatus.CLOSED)));
    }

    @ParameterizedTest
    @MethodSource("rejectedChanges")
    void setPriority_whenTheIncidentRejectsTheChange_savesAndAuditsNothing(DomainException error) {
        // given (criterios 4, 5, 6 y 9)
        when(incidentService.changePriority(42L, IncidentPriority.HIGH)).thenThrow(error);

        // when / then
        assertThat(catchThrowable(() -> service.setPriority(42L, IncidentPriority.HIGH, REASON, null))).isSameAs(error);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
        // spec 011, criterios 3 y 4: ni auditoría ni IncidentPriorityChanged
        verify(eventPublisher, never()).publishEvent(any(IncidentPriorityChanged.class));
    }

    @Test
    void setPriority_acceptingTheSuggestion_savesAssistedChangeAndAuditsIt() {
        // given (spec lifecycle/012, criterio 11)
        givenChange(null, IncidentPriority.HIGH, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        IncidentResponse response = service.setPriority(42L, IncidentPriority.HIGH, REASON, true);

        // then
        PriorityChange saved = savedChange();
        assertThat(saved.isAssisted()).isTrue();
        assertThat(saved.getNewPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(saved.getReason()).isEqualTo(REASON);
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("INCIDENT_PRIORITY_CHANGED");
        assertThat(audit.detail()).isEqualTo("sin prioridad → HIGH (asistida)");
        assertThat(response.priority()).isEqualTo(IncidentPriority.HIGH);
    }

    @Test
    void setPriority_acceptingTheSuggestion_readsItAfterChangingThePriority() {
        // given (spec lifecycle/012, decisión 9): la categoría es la de la incidencia que devuelve changePriority
        givenChange(IncidentPriority.LOW, IncidentPriority.HIGH, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, true);

        // then
        InOrder order = inOrder(currentUserService, incidentService, suggestions, repository, eventPublisher);
        order.verify(currentUserService).requireAnyRole(Role.OPERATOR);
        order.verify(incidentService).changePriority(42L, IncidentPriority.HIGH);
        order.verify(suggestions).findById(CATEGORY_ID);
        order.verify(repository).save(any(PriorityChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
    }

    @Test
    void setPriority_acceptingTheSuggestion_publishesPriorityChangedAfterTheAudit() {
        // given (specs lifecycle/011 y lifecycle/012): la prioridad sugerida aceptada también es un cambio real
        givenChange(IncidentPriority.LOW, IncidentPriority.HIGH, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, true);

        // then: comprobar la sugerencia → guardar → auditoría → evento
        InOrder order = inOrder(suggestions, repository, eventPublisher);
        order.verify(suggestions).findById(CATEGORY_ID);
        order.verify(repository).save(any(PriorityChange.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        order.verify(eventPublisher).publishEvent(any(IncidentPriorityChanged.class));
        PriorityChange saved = savedChange();
        assertThat(publishedPriorityChanged()).isEqualTo(new IncidentPriorityChanged(42L, IncidentPriority.LOW,
                IncidentPriority.HIGH, OPERATOR_ID, saved.getCreatedAt()));
    }

    @Test
    void setPriority_acceptingTheSuggestion_locksItForReadingBeforeReadingIt() {
        // given (revisión del código): el ADMIN no puede cambiar la sugerencia entre la comprobación y la confirmación
        givenChange(IncidentPriority.LOW, IncidentPriority.HIGH, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.HIGH, REASON, true);

        // then
        InOrder order = inOrder(suggestions);
        order.verify(suggestions).lockForRead(CATEGORY_ID);
        order.verify(suggestions).findById(CATEGORY_ID);
    }

    @Test
    void setPriority_acceptingADifferentPriority_throws422MismatchAndSavesNothing() {
        // given (spec lifecycle/012, criterio 12): la sugerida es HIGH y se pide URGENT
        givenChange(null, IncidentPriority.URGENT, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        Throwable error = catchThrowable(() -> service.setPriority(42L, IncidentPriority.URGENT, REASON, true));

        // then
        assertThat(error).isInstanceOf(PrioritySuggestionMismatchException.class);
        assertThat(((DomainException) error).code()).isEqualTo("PRIORITY_SUGGESTION_MISMATCH");
        assertThat(((DomainException) error).status().value()).isEqualTo(422);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void setPriority_acceptingOnIncidentWithoutCategory_throws422UnavailableAndSavesNothing() {
        // given (spec lifecycle/012, criterio 13)
        givenChange(null, IncidentPriority.HIGH, null);

        // when
        Throwable error = catchThrowable(() -> service.setPriority(42L, IncidentPriority.HIGH, REASON, true));

        // then
        assertThat(error).isInstanceOf(PrioritySuggestionUnavailableException.class);
        assertThat(((DomainException) error).code()).isEqualTo("PRIORITY_SUGGESTION_UNAVAILABLE");
        assertThat(((DomainException) error).status().value()).isEqualTo(422);
        verify(repository, never()).save(any());
        verifyNoInteractions(suggestions, eventPublisher);
    }

    @Test
    void setPriority_acceptingOnCategoryWithoutSuggestion_throws422UnavailableAndSavesNothing() {
        // given (spec lifecycle/012, criterio 13)
        givenChange(null, IncidentPriority.HIGH, CATEGORY_ID);
        when(suggestions.findById(CATEGORY_ID)).thenReturn(Optional.empty());

        // when
        Throwable error = catchThrowable(() -> service.setPriority(42L, IncidentPriority.HIGH, REASON, true));

        // then
        assertThat(error).isInstanceOf(PrioritySuggestionUnavailableException.class);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void setPriority_withoutAccepting_isManualEvenAgainstTheSuggestion(Boolean acceptedSuggestion) {
        // given (spec lifecycle/012, criterio 14): la categoría sugiere HIGH y se fija URGENT a mano
        givenChange(null, IncidentPriority.URGENT, CATEGORY_ID);
        givenSuggestion(IncidentPriority.HIGH);

        // when
        service.setPriority(42L, IncidentPriority.URGENT, REASON, acceptedSuggestion);

        // then
        assertThat(savedChange().isAssisted()).isFalse();
        assertThat(publishedAudit().detail()).isEqualTo("sin prioridad → URGENT");
        verifyNoInteractions(suggestions);
    }

    @ParameterizedTest
    @MethodSource("rejectedChanges")
    void setPriority_acceptingWhenTheIncidentRejectsTheChange_propagatesBeforeReadingTheSuggestion(
            DomainException error) {
        // given (spec lifecycle/012, criterio 16): los 404 y 409 de changePriority van antes que los 422
        when(incidentService.changePriority(42L, IncidentPriority.HIGH)).thenThrow(error);

        // when / then
        assertThat(catchThrowable(() -> service.setPriority(42L, IncidentPriority.HIGH, REASON, true)))
                .isSameAs(error);
        verifyNoInteractions(suggestions, eventPublisher);
        verify(repository, never()).save(any());
    }

    @Test
    void history_withAssistedAndManualChanges_returnsAssistedOfEach() {
        // given (spec lifecycle/012, criterio 17)
        givenRole(Role.OPERATOR);
        when(incidentService.findForCurrentUser(42L)).thenReturn(incident(IncidentPriority.URGENT));
        when(repository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(21)))
                .thenReturn(List.of(changeOf(2L, true), changeOf(1L)));

        // when
        CursorPage<PriorityChangeResponse> page = service.history(42L, 20, null);

        // then
        assertThat(page.items()).extracting(PriorityChangeResponse::assisted).containsExactly(true, false);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "ADMIN"})
    void history_asStaff_returnsNewestFirst(Role role) {
        // given (criterio 7)
        givenRole(role);
        when(incidentService.findForCurrentUser(42L)).thenReturn(incident(IncidentPriority.URGENT));
        when(repository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(3)))
                .thenReturn(List.of(changeOf(2L), changeOf(1L)));

        // when
        CursorPage<PriorityChangeResponse> page = service.history(42L, 2, null);

        // then
        verify(currentUserService).requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        assertThat(page.items()).extracting(PriorityChangeResponse::id).containsExactly(2L, 1L);
        assertThat(page.items().get(0).oldPriority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(page.items().get(0).newPriority()).isEqualTo(IncidentPriority.URGENT);
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void history_withToken_queriesAfterCursor() {
        // given
        givenRole(Role.OPERATOR);
        Instant cursorTime = Instant.parse("2026-10-30T10:00:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        when(incidentService.findForCurrentUser(42L)).thenReturn(incident(IncidentPriority.URGENT));
        when(repository.findByIncidentIdAfter(42L, cursorTime, 10L, Limit.of(3)))
                .thenReturn(List.of(changeOf(9L), changeOf(8L), changeOf(7L)));

        // when
        CursorPage<PriorityChangeResponse> page = service.history(42L, 2, token);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void history_asCitizen_propagates403BeforeReadingAnything() {
        // given (criterio 7)
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);

        // when / then
        assertThat(catchThrowable(() -> service.history(42L, 20, null))).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(incidentService, repository);
    }

    @Test
    void history_onMissingIncident_propagates404() {
        // given (criterio 7)
        givenRole(Role.OPERATOR);
        when(incidentService.findForCurrentUser(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        assertThat(catchThrowable(() -> service.history(42L, 20, null)))
                .isInstanceOf(IncidentNotFoundException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void history_withUndecodableToken_throws400WithoutReadingIncidentOrHistory() {
        // given
        givenRole(Role.OPERATOR);

        // when / then
        assertThat(catchThrowable(() -> service.history(42L, 20, "%%%")))
                .isInstanceOf(PageCursor.InvalidPageTokenException.class);
        verifyNoInteractions(incidentService, repository);
    }

    @Test
    @Tag("regression")
    void history_asTechnician_returnsOnlyTheLastChangeWithoutNameAndIgnoresTheToken() {
        // given (spec lifecycle/023, criterio 6)
        givenRole(Role.TECHNICIAN);
        when(incidentService.findForCurrentUser(42L)).thenReturn(incident(IncidentPriority.URGENT));
        when(repository.findByIncidentIdOrderByCreatedAtDescIdDesc(42L, Limit.of(1)))
                .thenReturn(List.of(changeOf(2L)));

        // when
        CursorPage<PriorityChangeResponse> page = service.history(42L, 20, "%%%");

        // then
        assertThat(page.items()).extracting(PriorityChangeResponse::id).containsExactly(2L);
        assertThat(page.items().get(0).actor().name()).isNull();
        assertThat(page.items().get(0).actor().role()).isNull();
        assertThat(page.nextPageToken()).isNull();
        verifyNoInteractions(userDirectory);
    }

    private void givenRole(Role role) {
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
    }

    private void givenChange(IncidentPriority oldPriority, IncidentPriority newPriority) {
        when(incidentService.changePriority(42L, newPriority))
                .thenReturn(new IncidentPriorityChange(oldPriority, incident(newPriority)));
    }

    private void givenChange(IncidentPriority oldPriority, IncidentPriority newPriority, Long categoryId) {
        when(incidentService.changePriority(42L, newPriority))
                .thenReturn(new IncidentPriorityChange(oldPriority, incident(newPriority, categoryId)));
    }

    private void givenSuggestion(IncidentPriority priority) {
        when(suggestions.findById(CATEGORY_ID)).thenReturn(Optional.of(PrioritySuggestion.create(CATEGORY_ID,
                priority, 9L, Instant.parse("2026-12-01T10:00:00Z"))));
    }

    private PriorityChange savedChange() {
        ArgumentCaptor<PriorityChange> captor = ArgumentCaptor.forClass(PriorityChange.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private AuditableAction publishedAudit() {
        return publishedOnce(AuditableAction.class);
    }

    private IncidentPriorityChanged publishedPriorityChanged() {
        return publishedOnce(IncidentPriorityChanged.class);
    }

    /**
     * El único evento publicado de ese tipo. Un cambio confirmado publica exactamente dos eventos (auditoría y
     * IncidentPriorityChanged): falla si hay otro más o si falta alguno.
     */
    private <T> T publishedOnce(Class<T> type) {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publishEvent(captor.capture());
        List<T> events = captor.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
        assertThat(events).hasSize(1);
        return events.get(0);
    }

    private static PriorityChange changeOf(Long id) {
        return changeOf(id, false);
    }

    private static PriorityChange changeOf(Long id, boolean assisted) {
        PriorityChange change = PriorityChange.record(42L, OPERATOR_ID, IncidentPriority.MEDIUM,
                IncidentPriority.URGENT, REASON, assisted, Instant.parse("2026-10-30T10:00:00Z"));
        ReflectionTestUtils.setField(change, "id", id);
        return change;
    }

    private static IncidentResponse incident(IncidentPriority priority) {
        return incident(priority, null);
    }

    private static IncidentResponse incident(IncidentPriority priority, Long categoryId) {
        Instant now = Instant.parse("2026-10-30T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada", "Calle Larios", categoryId, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.VALIDATED, priority, now, now);
    }
}
