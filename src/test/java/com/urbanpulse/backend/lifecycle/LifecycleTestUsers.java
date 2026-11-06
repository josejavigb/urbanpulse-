package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Apoyo de los tests de integración de lifecycle: simula al usuario actual en el CurrentUserService de prueba.
 */
final class LifecycleTestUsers {

    private LifecycleTestUsers() {
    }

    /**
     * Configura el usuario actual con su id y su único rol. requireAnyRole se comporta como el real: lanza
     * ForbiddenException si ningún rol coincide. Sin esto, el mock dejaría pasar cualquier rol y los 403 no probarían
     * nada.
     */
    static void asUser(CurrentUserService currentUserService, long userId, Role role) {
        when(currentUserService.currentUserId()).thenReturn(userId);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(role));
        doAnswer(invocation -> {
            boolean allowed = Arrays.stream(invocation.getArguments())
                    .flatMap(LifecycleTestUsers::rolesOf)
                    .anyMatch(argument -> argument == role);
            if (!allowed) {
                throw new ForbiddenException();
            }
            return null;
        }).when(currentUserService).requireAnyRole(any(Role[].class));   // any() solo encaja con un único rol
    }

    /** Expande el argumento varargs de requireAnyRole a sus roles; cualquier otro argumento se devuelve tal cual. */
    private static Stream<Object> rolesOf(Object argument) {
        if (argument instanceof Role[] roles) {
            return Arrays.stream(roles);
        }
        return Stream.of(argument);
    }
}
