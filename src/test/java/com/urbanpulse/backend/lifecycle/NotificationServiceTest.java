package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final long USER = 8L;

    @Mock
    private NotificationRepository repository;

    @Mock
    private CurrentUserService currentUserService;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(repository, currentUserService);
    }

    @Test
    void findMine_withoutToken_queriesFirstPageOfTheCurrentUserWithPageSizePlusOne() {
        // given (criterio 6)
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.findByRecipientIdOrderByCreatedAtDescIdDesc(USER, Limit.of(3)))
                .thenReturn(List.of(notificationOf(2L), notificationOf(1L)));

        // when
        CursorPage<NotificationResponse> page = service.findMine(2, null, null, null);

        // then
        assertThat(page.items()).extracting(NotificationResponse::id).containsExactly(2L, 1L);
        assertThat(page.items().get(0).incidentId()).isEqualTo(42L);
        assertThat(page.items().get(0).message()).isEqualTo("Mensaje");
        assertThat(page.items().get(0).read()).isFalse();
        assertThat(page.items().get(0).createdAt()).isEqualTo(Instant.parse("2026-10-29T10:00:00Z"));
        assertThat(page.nextPageToken()).isNull();
    }

    @Test
    void findMine_withToken_queriesAfterCursor() {
        // given
        Instant cursorTime = Instant.parse("2026-10-29T10:00:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.findByRecipientIdAfter(USER, cursorTime, 10L, Limit.of(3)))
                .thenReturn(List.of(notificationOf(9L), notificationOf(8L), notificationOf(7L)));

        // when
        CursorPage<NotificationResponse> page = service.findMine(2, token, null, null);

        // then
        assertThat(page.items()).hasSize(2);
        assertThat(page.nextPageToken()).isNotNull();
    }

    @Test
    void findMine_withUndecodableToken_throws400WithoutQuerying() {
        // when
        PageCursor.InvalidPageTokenException exception = catchThrowableOfType(
                () -> service.findMine(20, "%%%", null, null), PageCursor.InvalidPageTokenException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void findMine_withoutSession_propagates401WithoutQuerying() {
        // given
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException exception = catchThrowableOfType(
                () -> service.findMine(20, null, null, null), UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void findMine_withADay_queriesFromItsMadridMidnightToTheNextOne() {
        // given (spec lifecycle/019, criterio 2 y decisión 2): en diciembre Madrid va una hora por delante de UTC
        when(currentUserService.currentUserId()).thenReturn(USER);
        LocalDate day = LocalDate.of(2026, 12, 7);
        when(repository.findByRecipientIdInRange(USER, Instant.parse("2026-12-06T23:00:00Z"),
                Instant.parse("2026-12-07T23:00:00Z"), Limit.of(3))).thenReturn(List.of(notificationOf(4L)));

        // when
        CursorPage<NotificationResponse> page = service.findMine(2, null, day, day);

        // then
        assertThat(page.items()).extracting(NotificationResponse::id).containsExactly(4L);
        verify(repository, never()).findByRecipientIdOrderByCreatedAtDescIdDesc(any(), any());
    }

    @Test
    void findMine_withOnlyCreatedFrom_hasNoUpperLimit() {
        // given (spec lifecycle/019, criterio 3)
        when(currentUserService.currentUserId()).thenReturn(USER);

        // when
        service.findMine(20, null, LocalDate.of(2026, 12, 6), null);

        // then
        verify(repository).findByRecipientIdInRange(USER, Instant.parse("2026-12-05T23:00:00Z"),
                NotificationService.MAX_CREATED_AT, Limit.of(21));
    }

    @Test
    void findMine_withOnlyCreatedTo_hasNoLowerLimit() {
        // given (spec lifecycle/019, criterio 3)
        when(currentUserService.currentUserId()).thenReturn(USER);

        // when
        service.findMine(20, null, null, LocalDate.of(2026, 12, 6));

        // then
        verify(repository).findByRecipientIdInRange(USER, NotificationService.MIN_CREATED_AT,
                Instant.parse("2026-12-06T23:00:00Z"), Limit.of(21));
    }

    @Test
    void findMine_withRangeAndToken_queriesInRangeAfterTheCursor() {
        // given (spec lifecycle/019, criterio 4): el token no guarda el filtro; se envía otra vez con cada página
        Instant cursorTime = Instant.parse("2026-12-07T10:00:00Z");
        String token = new PageCursor(cursorTime, 10L).encode();
        when(currentUserService.currentUserId()).thenReturn(USER);
        LocalDate day = LocalDate.of(2026, 12, 7);

        // when
        service.findMine(2, token, day, day);

        // then
        verify(repository).findByRecipientIdInRangeAfter(USER, Instant.parse("2026-12-06T23:00:00Z"),
                Instant.parse("2026-12-07T23:00:00Z"), cursorTime, 10L, Limit.of(3));
    }

    @Test
    void findMine_withFromAfterTo_throws422OnCreatedFromWithoutQuerying() {
        // given (spec lifecycle/019, criterio 7)
        when(currentUserService.currentUserId()).thenReturn(USER);

        // when
        InvalidNotificationFilterException exception = catchThrowableOfType(
                () -> service.findMine(20, null, LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 6)),
                InvalidNotificationFilterException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.field()).isEqualTo("createdFrom");
        assertThat(exception.getMessage()).isEqualTo("createdFrom no puede ser posterior a createdTo");
        verifyNoInteractions(repository);
    }

    @Test
    void findMine_withUnrepresentableCreatedTo_throws422OnCreatedToWithoutQuerying() {
        // given (spec lifecycle/019, criterio 9): el día siguiente a LocalDate.MAX no existe
        when(currentUserService.currentUserId()).thenReturn(USER);

        // when
        InvalidNotificationFilterException exception = catchThrowableOfType(
                () -> service.findMine(20, null, null, LocalDate.MAX), InvalidNotificationFilterException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.field()).isEqualTo("createdTo");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({"-5000-01-01, , createdFrom", ", +300000-12-31, createdTo"})
    @Tag("regression")
    void findMine_withADayPostgresCannotStore_throws422OnItsFieldWithoutQuerying(LocalDate from, LocalDate to,
                                                                                 String field) {
        // given (revisión de la PR #332): Java los convierte, pero PostgreSQL no guarda instantes tan lejanos
        when(currentUserService.currentUserId()).thenReturn(USER);

        // when
        InvalidNotificationFilterException exception = catchThrowableOfType(
                () -> service.findMine(20, null, from, to), InvalidNotificationFilterException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.field()).isEqualTo(field);
        verifyNoInteractions(repository);
    }

    @Test
    void findMine_withFilterButWithoutSession_propagates401WithoutQuerying() {
        // given (spec lifecycle/019, criterio 12)
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException exception = catchThrowableOfType(
                () -> service.findMine(20, null, LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 6)),
                UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void markRead_ownNotification_marksItAndReturnsIt() {
        // given (criterio 7)
        Notification notification = notificationOf(5L);
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.findByIdAndRecipientId(5L, USER)).thenReturn(Optional.of(notification));

        // when
        NotificationResponse response = service.markRead(5L);

        // then
        assertThat(notification.isRead()).isTrue();
        assertThat(response.id()).isEqualTo(5L);
        assertThat(response.read()).isTrue();
    }

    @Test
    void markRead_alreadyRead_answersTheSame() {
        // given (criterio 7: es idempotente)
        Notification notification = notificationOf(5L);
        notification.markRead();
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.findByIdAndRecipientId(5L, USER)).thenReturn(Optional.of(notification));

        // when
        NotificationResponse response = service.markRead(5L);

        // then
        assertThat(response.read()).isTrue();
    }

    @Test
    void markRead_missingOrOthersNotification_throws404() {
        // given: no se distingue si no existe o es de otra persona
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.findByIdAndRecipientId(5L, USER)).thenReturn(Optional.empty());

        // when
        NotificationNotFoundException exception = catchThrowableOfType(
                () -> service.markRead(5L), NotificationNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("NOTIFICATION_NOT_FOUND");
        assertThat(exception.getMessage()).isEqualTo("No existe la notificación 5");
        verify(repository).findByIdAndRecipientId(5L, USER);
    }

    @Test
    void markRead_withoutSession_propagates401WithoutQuerying() {
        // given
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException exception = catchThrowableOfType(
                () -> service.markRead(5L), UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    @Test
    void countMyUnread_returnsTheCountOfTheCurrentUser() {
        // given (spec lifecycle/009, criterio 1)
        when(currentUserService.currentUserId()).thenReturn(USER);
        when(repository.countByRecipientIdAndReadFalse(USER)).thenReturn(3L);

        // when
        UnreadNotificationCountResponse response = service.countMyUnread();

        // then
        assertThat(response.unreadCount()).isEqualTo(3L);
    }

    @Test
    void countMyUnread_withoutSession_propagates401WithoutQuerying() {
        // given (criterio 5)
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException exception = catchThrowableOfType(
                () -> service.countMyUnread(), UnauthenticatedException.class);

        // then
        assertThat(exception).isNotNull();
        verifyNoInteractions(repository);
    }

    private static Notification notificationOf(Long id) {
        Notification notification = Notification.create(USER, 42L, "Mensaje", "CommentAdded:" + id,
                Instant.parse("2026-10-29T10:00:00Z"));
        ReflectionTestUtils.setField(notification, "id", id);
        return notification;
    }
}
