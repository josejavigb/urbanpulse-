package com.urbanpulse.backend.identity.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** Los nombres de los actores de una página (spec frontend/008, criterio 13). */
@ExtendWith(MockitoExtension.class)
class AuditLogQueryServiceTest {

    @Mock
    private AuditLogRepository repository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private CurrentUserService currentUserService;

    @InjectMocks
    private AuditLogQueryService service;

    @Test
    void actorNames_readsEveryNameOfThePageInOneQuery_withoutRepeatsOrNulls() {
        // given: una página con actores repetidos y acciones del sistema
        when(userRepository.findAllById(List.of(7L, 8L))).thenReturn(List.of(user(7L, "Ana"), user(8L, "Luis")));

        // when
        var names = service.actorNames(Arrays.asList(7L, null, 8L, 7L));

        // then: una sola consulta, con cada id una vez
        verify(userRepository).findAllById(List.of(7L, 8L));
        assertThat(names).containsExactlyInAnyOrderEntriesOf(java.util.Map.of(7L, "Ana", 8L, "Luis"));
    }

    @Test
    void actorNames_withOnlySystemActions_doesNotQuery() {
        // when
        var names = service.actorNames(Arrays.asList(null, null));

        // then
        assertThat(names).isEmpty();
        verify(userRepository, never()).findAllById(any());
    }

    private static User user(Long id, String fullName) {
        User user = User.register(fullName.toLowerCase() + "@ejemplo.es", "hash", fullName, Role.OPERATOR, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
