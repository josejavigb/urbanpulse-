package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreference;
import com.urbanpulse.backend.lifecycle.domain.NotificationPreferenceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationPreferenceServiceTest {

    @Mock
    private NotificationPreferenceRepository repository;

    @Mock
    private CurrentUserService currentUserService;

    @Test
    void findMine_withoutRow_returnsDisabled() {
        // given (criterio 5): nunca la ha cambiado
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findByUserId(7L)).thenReturn(Optional.empty());

        // when / then
        assertThat(service().findMine()).isEqualTo(new NotificationPreferenceResponse(false));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void findMine_withRow_returnsItsValue(boolean emailEnabled) {
        // given
        NotificationPreference preference = mock(NotificationPreference.class);
        when(preference.isEmailEnabled()).thenReturn(emailEnabled);
        when(currentUserService.currentUserId()).thenReturn(7L);
        when(repository.findByUserId(7L)).thenReturn(Optional.of(preference));

        // when / then
        assertThat(service().findMine()).isEqualTo(new NotificationPreferenceResponse(emailEnabled));
    }

    @Test
    void updateMine_upsertsTheCurrentUserAndReturnsTheValue() {
        // given (criterio 5): solo la suya, la del usuario actual
        when(currentUserService.currentUserId()).thenReturn(7L);

        // when
        NotificationPreferenceResponse response = service().updateMine(true);

        // then
        assertThat(response).isEqualTo(new NotificationPreferenceResponse(true));
        verify(repository).upsert(eq(7L), eq(true), any(Instant.class));
    }

    @Test
    void findMineAndUpdateMine_withoutSession_propagate401WithoutTouchingTheRepository() {
        // given
        when(currentUserService.currentUserId()).thenThrow(new UnauthenticatedException());

        // when
        UnauthenticatedException onFind = catchThrowableOfType(() -> service().findMine(),
                UnauthenticatedException.class);
        UnauthenticatedException onUpdate = catchThrowableOfType(() -> service().updateMine(true),
                UnauthenticatedException.class);

        // then
        assertThat(onFind).isNotNull();
        assertThat(onUpdate).isNotNull();
        verifyNoInteractions(repository);
    }

    private NotificationPreferenceService service() {
        return new NotificationPreferenceService(repository, currentUserService);
    }
}
