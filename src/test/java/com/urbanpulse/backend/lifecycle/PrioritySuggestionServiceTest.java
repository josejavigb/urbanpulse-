package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestion;
import com.urbanpulse.backend.lifecycle.domain.PrioritySuggestionRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.DomainException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Sugerencias de prioridad por categoría (spec lifecycle/012, criterios 1 a 3 y 5 a 9).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PrioritySuggestionServiceTest {

    private static final Long ADMIN_ID = 9L;
    private static final Long CATEGORY_ID = 3L;
    private static final Instant EARLIER = Instant.parse("2026-12-01T10:00:00Z");

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private CatalogService catalogService;

    @Mock
    private IncidentService incidentService;

    @Mock
    private PrioritySuggestionRepository repository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private PrioritySuggestionService service;

    @BeforeEach
    void setUp() {
        service = new PrioritySuggestionService(currentUserService, catalogService, incidentService, repository,
                eventPublisher);
        when(currentUserService.currentUserId()).thenReturn(ADMIN_ID);
        when(catalogService.categoryExists(CATEGORY_ID)).thenReturn(true);
        when(repository.findById(CATEGORY_ID)).thenReturn(Optional.empty());
        when(repository.save(any(PrioritySuggestion.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void set_onCategoryWithoutSuggestion_createsItAndAuditsIt() {
        // when (criterio 1)
        PrioritySuggestionSetResult result = service.set(CATEGORY_ID, IncidentPriority.HIGH);

        // then
        assertThat(result.created()).isTrue();
        assertThat(result.suggestion().categoryId()).isEqualTo(CATEGORY_ID);
        assertThat(result.suggestion().priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(result.suggestion().updatedBy()).isEqualTo(ADMIN_ID);
        assertThat(result.suggestion().updatedAt()).isNotNull();
        PrioritySuggestion saved = savedSuggestion();
        assertThat(saved.getCategoryId()).isEqualTo(CATEGORY_ID);
        assertThat(saved.getPriority()).isEqualTo(IncidentPriority.HIGH);
        // la auditoría va después de guardar
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(PrioritySuggestion.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("PRIORITY_SUGGESTION_SET");
        assertThat(audit.resourceType()).isEqualTo("CATEGORY");
        assertThat(audit.resourceId()).isEqualTo(CATEGORY_ID);
        assertThat(audit.actorId()).isEqualTo(ADMIN_ID);
        assertThat(audit.detail()).isEqualTo("sin sugerencia → HIGH");
        assertThat(audit.occurredAt()).isEqualTo(saved.getUpdatedAt());
    }

    @Test
    void set_onCategoryWithAnotherSuggestion_replacesItAndAuditsIt() {
        // given (criterio 2)
        givenSuggestion(IncidentPriority.MEDIUM);

        // when
        PrioritySuggestionSetResult result = service.set(CATEGORY_ID, IncidentPriority.HIGH);

        // then
        assertThat(result.created()).isFalse();
        assertThat(result.suggestion().priority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(result.suggestion().updatedBy()).isEqualTo(ADMIN_ID);
        assertThat(result.suggestion().updatedAt()).isAfter(EARLIER);
        assertThat(savedSuggestion().getPriority()).isEqualTo(IncidentPriority.HIGH);
        assertThat(publishedAudit().detail()).isEqualTo("MEDIUM → HIGH");
    }

    @Test
    void setAndRemove_lockTheCategoryBeforeReadingItsSuggestion() {
        // given (revisión del código): dos administradores a la vez sobre la misma categoría se hacen uno detrás de otro
        givenSuggestion(IncidentPriority.MEDIUM);

        // when
        service.set(CATEGORY_ID, IncidentPriority.HIGH);
        service.remove(CATEGORY_ID);

        // then
        InOrder order = inOrder(repository);
        order.verify(repository).lockForChange(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
        order.verify(repository).lockForChange(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
    }

    @Test
    void set_withTheSamePriority_returnsItWithoutSavingOrAuditing() {
        // given (criterio 2): ya es MEDIUM
        givenSuggestion(IncidentPriority.MEDIUM);

        // when
        PrioritySuggestionSetResult result = service.set(CATEGORY_ID, IncidentPriority.MEDIUM);

        // then: sin cambio no se toca la fila ni updatedAt (plan, decisión 2)
        assertThat(result.created()).isFalse();
        assertThat(result.suggestion().priority()).isEqualTo(IncidentPriority.MEDIUM);
        assertThat(result.suggestion().updatedBy()).isEqualTo(ADMIN_ID);
        assertThat(result.suggestion().updatedAt()).isEqualTo(EARLIER);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void set_onInactiveOrMissingCategory_throws422WithoutSavingOrAuditing() {
        // given (criterio 3): categoryExists es falso para una categoría inactiva o que no existe
        when(catalogService.categoryExists(CATEGORY_ID)).thenReturn(false);

        // when
        Throwable error = catchThrowable(() -> service.set(CATEGORY_ID, IncidentPriority.HIGH));

        // then
        assertThat(error).isInstanceOf(InvalidCategoryException.class);
        assertThat(((DomainException) error).code()).isEqualTo("INVALID_CATEGORY");
        assertThat(((DomainException) error).status().value()).isEqualTo(422);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void remove_existingSuggestion_deletesItAndAuditsWithoutCheckingTheCatalog() {
        // given (criterio 5): también para una categoría dada de baja, así que no se consulta el catálogo
        PrioritySuggestion suggestion = givenSuggestion(IncidentPriority.HIGH);

        // when
        service.remove(CATEGORY_ID);

        // then
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).delete(suggestion);
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("PRIORITY_SUGGESTION_REMOVED");
        assertThat(audit.resourceType()).isEqualTo("CATEGORY");
        assertThat(audit.resourceId()).isEqualTo(CATEGORY_ID);
        assertThat(audit.actorId()).isEqualTo(ADMIN_ID);
        assertThat(audit.detail()).isEqualTo("HIGH → sin sugerencia");
        verifyNoInteractions(catalogService);
    }

    @Test
    void remove_withoutSuggestion_throws404WithoutAuditing() {
        // when (criterio 5)
        Throwable error = catchThrowable(() -> service.remove(CATEGORY_ID));

        // then
        assertThat(error).isInstanceOf(PrioritySuggestionNotFoundException.class);
        assertThat(((DomainException) error).code()).isEqualTo("PRIORITY_SUGGESTION_NOT_FOUND");
        assertThat(((DomainException) error).status().value()).isEqualTo(404);
        verify(repository, never()).delete(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void list_asAdmin_returnsTheSuggestionsInRepositoryOrder() {
        // given (criterio 6)
        when(repository.findAllByOrderByCategoryIdAsc()).thenReturn(List.of(
                PrioritySuggestion.create(1L, IncidentPriority.LOW, ADMIN_ID, EARLIER),
                PrioritySuggestion.create(2L, IncidentPriority.URGENT, ADMIN_ID, EARLIER)));

        // when
        List<PrioritySuggestionResponse> list = service.list();

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(list).extracting(PrioritySuggestionResponse::categoryId).containsExactly(1L, 2L);
        assertThat(list).extracting(PrioritySuggestionResponse::priority)
                .containsExactly(IncidentPriority.LOW, IncidentPriority.URGENT);
    }

    static Stream<Arguments> adminActionsAndRoleErrors() {
        return Stream.of(new UnauthenticatedException(), new ForbiddenException()).flatMap(error -> Stream.of(
                Arguments.of("list", error),
                Arguments.of("set", error),
                Arguments.of("remove", error)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("adminActionsAndRoleErrors")
    void adminActions_withoutSessionOrAdminRole_propagateAndTouchNothing(String action, DomainException error) {
        // given (criterio 7)
        givenSuggestion(IncidentPriority.HIGH);
        doThrow(error).when(currentUserService).requireAnyRole(Role.ADMIN);

        // when / then
        assertThat(catchThrowable(adminAction(action))).isSameAs(error);
        verifyNoInteractions(catalogService, repository, eventPublisher);
    }

    @Test
    void set_withTheRole_checksItBeforeTheCatalogAndTheRepository() {
        // when (criterio 7, plan decisión 3)
        service.set(CATEGORY_ID, IncidentPriority.HIGH);

        // then
        InOrder order = inOrder(currentUserService, catalogService, repository);
        order.verify(currentUserService).requireAnyRole(Role.ADMIN);
        order.verify(catalogService).categoryExists(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"OPERATOR", "TECHNICIAN", "ADMIN"})
    void forIncident_withSuggestedCategory_returnsTheSuggestion(Role role) {
        // given (criterio 8): el rol se comprueba con los del personal
        when(incidentService.findById(42L)).thenReturn(incident(CATEGORY_ID));
        givenSuggestion(IncidentPriority.HIGH);

        // when
        IncidentPrioritySuggestionResponse response = service.forIncident(42L);

        // then
        verify(currentUserService).requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);
        assertThat(response).isEqualTo(new IncidentPrioritySuggestionResponse(42L, CATEGORY_ID, IncidentPriority.HIGH));
    }

    @Test
    void forIncident_withCategoryWithoutSuggestion_returnsNullSuggestedPriority() {
        // given (criterio 9)
        when(incidentService.findById(42L)).thenReturn(incident(CATEGORY_ID));

        // when
        IncidentPrioritySuggestionResponse response = service.forIncident(42L);

        // then
        assertThat(response).isEqualTo(new IncidentPrioritySuggestionResponse(42L, CATEGORY_ID, null));
    }

    @Test
    void forIncident_withoutCategory_returnsNullsWithoutReadingSuggestions() {
        // given (criterio 9)
        when(incidentService.findById(42L)).thenReturn(incident(null));

        // when
        IncidentPrioritySuggestionResponse response = service.forIncident(42L);

        // then
        assertThat(response).isEqualTo(new IncidentPrioritySuggestionResponse(42L, null, null));
        verifyNoInteractions(repository);
    }

    @Test
    void forIncident_asCitizen_propagates403WithoutReadingAnything() {
        // given (criterio 10)
        doThrow(new ForbiddenException()).when(currentUserService)
                .requireAnyRole(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);

        // when / then
        assertThat(catchThrowable(() -> service.forIncident(42L))).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(incidentService, repository);
    }

    @Test
    void forIncident_onMissingIncident_propagates404() {
        // given (criterio 10)
        when(incidentService.findById(42L)).thenThrow(new IncidentNotFoundException(42L));

        // when / then
        assertThat(catchThrowable(() -> service.forIncident(42L))).isInstanceOf(IncidentNotFoundException.class);
        verifyNoInteractions(repository);
    }

    private ThrowingCallable adminAction(String action) {
        return switch (action) {
            case "list" -> service::list;
            case "set" -> () -> service.set(CATEGORY_ID, IncidentPriority.LOW);
            default -> () -> service.remove(CATEGORY_ID);
        };
    }

    private PrioritySuggestion givenSuggestion(IncidentPriority priority) {
        PrioritySuggestion suggestion = PrioritySuggestion.create(CATEGORY_ID, priority, ADMIN_ID, EARLIER);
        when(repository.findById(CATEGORY_ID)).thenReturn(Optional.of(suggestion));
        return suggestion;
    }

    private PrioritySuggestion savedSuggestion() {
        ArgumentCaptor<PrioritySuggestion> captor = ArgumentCaptor.forClass(PrioritySuggestion.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private AuditableAction publishedAudit() {
        ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(AuditableAction.class);
        return (AuditableAction) captor.getValue();
    }

    private static IncidentResponse incident(Long categoryId) {
        Instant now = Instant.parse("2026-10-30T09:30:00Z");
        return new IncidentResponse(42L, UUID.fromString("5d0f3c1e-8a4b-4f6e-9c2d-1a7b3e5f9d42"), 8L, "Farola apagada",
                "Calle Larios", categoryId, 36.7196, -4.4214,
                LocationSource.MAP, null, null, IncidentStatus.VALIDATED, null, now, now);
    }
}
