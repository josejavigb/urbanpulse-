package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CatalogService;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.incidents.InvalidCategoryException;
import com.urbanpulse.backend.lifecycle.domain.AutoCloseDeadline;
import com.urbanpulse.backend.lifecycle.domain.AutoCloseDeadlineRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import com.urbanpulse.backend.shared.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Plazos de cierre por categoría (spec lifecycle/017, criterios 1 a 3 y 5 a 7).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AutoCloseDeadlineServiceTest {

    private static final Long ADMIN_ID = 9L;
    private static final Long CATEGORY_ID = 3L;
    private static final int DEFAULT_DAYS = 7;
    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-12-01T10:00:00Z");

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private CatalogService catalogService;

    @Mock
    private AutoCloseDeadlineRepository repository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private AutoCloseDeadlineService service;

    @BeforeEach
    void setUp() {
        service = new AutoCloseDeadlineService(currentUserService, catalogService, repository, eventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC), DEFAULT_DAYS);
        when(currentUserService.currentUserId()).thenReturn(ADMIN_ID);
        when(catalogService.categoryExists(CATEGORY_ID)).thenReturn(true);
        when(repository.findById(CATEGORY_ID)).thenReturn(Optional.empty());
        when(repository.save(any(AutoCloseDeadline.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void set_onCategoryWithoutDeadline_createsItAndAuditsIt() {
        // when (criterio 1)
        AutoCloseDeadlineSetResult result = service.set(CATEGORY_ID, 15);

        // then
        assertThat(result.created()).isTrue();
        assertThat(result.deadline().categoryId()).isEqualTo(CATEGORY_ID);
        assertThat(result.deadline().days()).isEqualTo(15);
        assertThat(savedDeadline().getUpdatedBy()).isEqualTo(ADMIN_ID);
        assertThat(savedDeadline().getUpdatedAt()).isEqualTo(NOW);
        AutoCloseDeadline saved = savedDeadline();
        assertThat(saved.getCategoryId()).isEqualTo(CATEGORY_ID);
        assertThat(saved.getDays()).isEqualTo(15);
        // la auditoría va después de guardar
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).save(any(AutoCloseDeadline.class));
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("AUTO_CLOSE_DEADLINE_SET");
        assertThat(audit.resourceType()).isEqualTo("CATEGORY");
        assertThat(audit.resourceId()).isEqualTo(CATEGORY_ID);
        assertThat(audit.actorId()).isEqualTo(ADMIN_ID);
        assertThat(audit.detail()).isEqualTo("plazo general → 15 días");
        assertThat(audit.occurredAt()).isEqualTo(saved.getUpdatedAt());
    }

    @Test
    void set_onCategoryWithAnotherDeadline_replacesItAndAuditsIt() {
        // given (criterio 2)
        givenDeadline(10);

        // when
        AutoCloseDeadlineSetResult result = service.set(CATEGORY_ID, 15);

        // then
        assertThat(result.created()).isFalse();
        assertThat(result.deadline().days()).isEqualTo(15);
        assertThat(savedDeadline().getUpdatedBy()).isEqualTo(ADMIN_ID);
        assertThat(savedDeadline().getUpdatedAt()).isEqualTo(NOW);
        assertThat(savedDeadline().getDays()).isEqualTo(15);
        assertThat(publishedAudit().detail()).isEqualTo("10 días → 15 días");
    }

    @Test
    void set_withTheSameDays_returnsItWithoutSavingOrAuditing() {
        // given (criterio 2): ya es 15
        AutoCloseDeadline unchanged = givenDeadline(15);

        // when
        AutoCloseDeadlineSetResult result = service.set(CATEGORY_ID, 15);

        // then: sin cambio no se toca la fila ni updatedAt
        assertThat(result.created()).isFalse();
        assertThat(result.deadline().days()).isEqualTo(15);
        assertThat(unchanged.getUpdatedAt()).isEqualTo(EARLIER);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void setAndRemove_lockTheCategoryBeforeReadingItsDeadline() {
        // given (decisión 11): dos administradores a la vez sobre la misma categoría se hacen uno detrás de otro
        givenDeadline(10);

        // when
        service.set(CATEGORY_ID, 15);
        service.remove(CATEGORY_ID);

        // then
        InOrder order = inOrder(repository);
        order.verify(repository).lockForChange(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
        order.verify(repository).lockForChange(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
    }

    @Test
    void set_onInactiveOrMissingCategory_throws422WithoutSavingOrAuditing() {
        // given (criterio 3): categoryExists es falso para una categoría inactiva o que no existe
        when(catalogService.categoryExists(CATEGORY_ID)).thenReturn(false);

        // when
        Throwable error = catchThrowable(() -> service.set(CATEGORY_ID, 15));

        // then
        assertThat(error).isInstanceOf(InvalidCategoryException.class);
        assertThat(((DomainException) error).code()).isEqualTo("INVALID_CATEGORY");
        assertThat(((DomainException) error).status().value()).isEqualTo(422);
        verify(repository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void remove_existingDeadline_deletesItAndAuditsWithoutCheckingTheCatalog() {
        // given (criterio 5): también para una categoría dada de baja, así que no se consulta el catálogo
        AutoCloseDeadline deadline = givenDeadline(15);

        // when
        service.remove(CATEGORY_ID);

        // then
        InOrder order = inOrder(repository, eventPublisher);
        order.verify(repository).delete(deadline);
        order.verify(eventPublisher).publishEvent(any(AuditableAction.class));
        AuditableAction audit = publishedAudit();
        assertThat(audit.action()).isEqualTo("AUTO_CLOSE_DEADLINE_REMOVED");
        assertThat(audit.resourceType()).isEqualTo("CATEGORY");
        assertThat(audit.resourceId()).isEqualTo(CATEGORY_ID);
        assertThat(audit.actorId()).isEqualTo(ADMIN_ID);
        assertThat(audit.detail()).isEqualTo("15 días → plazo general");
        assertThat(audit.occurredAt()).isEqualTo(NOW);
        verifyNoInteractions(catalogService);
    }

    @Test
    void remove_withoutDeadline_throws404WithoutAuditing() {
        // when (criterio 5)
        Throwable error = catchThrowable(() -> service.remove(CATEGORY_ID));

        // then
        assertThat(error).isInstanceOf(AutoCloseDeadlineNotFoundException.class);
        assertThat(((DomainException) error).code()).isEqualTo("AUTO_CLOSE_DEADLINE_NOT_FOUND");
        assertThat(((DomainException) error).status().value()).isEqualTo(404);
        assertThat(error.getMessage()).isEqualTo("La categoría no tiene plazo de cierre propio");
        verify(repository, never()).delete(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void list_asAdmin_returnsTheDefaultAndTheDeadlinesInRepositoryOrder() {
        // given (criterio 6)
        when(repository.findAllByOrderByCategoryIdAsc()).thenReturn(List.of(
                AutoCloseDeadline.create(1L, 3, ADMIN_ID, EARLIER),
                AutoCloseDeadline.create(2L, 30, ADMIN_ID, EARLIER)));

        // when
        AutoCloseDeadlinesResponse response = service.list();

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(response.defaultDays()).isEqualTo(DEFAULT_DAYS);
        assertThat(response.deadlines()).extracting(AutoCloseDeadlineResponse::categoryId).containsExactly(1L, 2L);
        assertThat(response.deadlines()).extracting(AutoCloseDeadlineResponse::days).containsExactly(3, 30);
    }

    @Test
    void daysByCategory_withoutCheckingTheRole_returnsEveryDeadline() {
        // given (decisión 9): la tarea lee todos los plazos al empezar, sin usuario
        when(repository.findAll()).thenReturn(List.of(AutoCloseDeadline.create(1L, 3, ADMIN_ID, EARLIER),
                AutoCloseDeadline.create(2L, 30, ADMIN_ID, EARLIER)));

        // when
        Map<Long, Integer> days = service.daysByCategory();

        // then
        assertThat(days).containsExactlyInAnyOrderEntriesOf(Map.of(1L, 3, 2L, 30));
        verifyNoInteractions(currentUserService);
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
        // given (criterio 7): requireAnyRole(ADMIN) da 401 sin sesión y 403 a cualquier otro rol, también al AUDITOR
        givenDeadline(15);
        doThrow(error).when(currentUserService).requireAnyRole(Role.ADMIN);

        // when / then
        assertThat(catchThrowable(adminAction(action))).isSameAs(error);
        verifyNoInteractions(catalogService, repository, eventPublisher);
    }

    @Test
    void set_withTheRole_checksItBeforeTheCatalogAndTheRepository() {
        // when (criterio 7: orden de errores del contrato)
        service.set(CATEGORY_ID, 15);

        // then
        InOrder order = inOrder(currentUserService, catalogService, repository);
        order.verify(currentUserService).requireAnyRole(Role.ADMIN);
        order.verify(catalogService).categoryExists(CATEGORY_ID);
        order.verify(repository).findById(CATEGORY_ID);
    }

    private ThrowingCallable adminAction(String action) {
        return switch (action) {
            case "list" -> service::list;
            case "set" -> () -> service.set(CATEGORY_ID, 20);
            default -> () -> service.remove(CATEGORY_ID);
        };
    }

    private AutoCloseDeadline givenDeadline(int days) {
        AutoCloseDeadline deadline = AutoCloseDeadline.create(CATEGORY_ID, days, ADMIN_ID, EARLIER);
        when(repository.findById(CATEGORY_ID)).thenReturn(Optional.of(deadline));
        return deadline;
    }

    private AutoCloseDeadline savedDeadline() {
        ArgumentCaptor<AutoCloseDeadline> captor = ArgumentCaptor.forClass(AutoCloseDeadline.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private AuditableAction publishedAudit() {
        ArgumentCaptor<AuditableAction> captor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(eventPublisher).publishEvent(captor.capture());
        return captor.getValue();
    }
}
