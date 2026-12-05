package com.urbanpulse.backend.identity.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * Un fallo de la base de datos llega al llamante: nunca se devuelve un conjunto vacío por un error (spec
 * identity/011, criterio 6). Así ningún consumidor confunde un fallo con "sin departamentos".
 */
class DatabaseUserDirectoryTest {

    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final DatabaseUserDirectory directory =
            new DatabaseUserDirectory(mock(UserRepository.class), memberships);

    @Test
    void departmentIdsOf_whenTheQueryFails_propagatesTheException() {
        // given
        when(memberships.findActiveDepartmentIds(anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.departmentIdsOf(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    void technicianIdsIn_whenTheQueryFails_propagatesTheException() {
        // given
        when(memberships.findUserIdsInActiveDepartment(anyLong(), any()))
                .thenThrow(new DataAccessResourceFailureException("base de datos caída"));

        // when / then
        assertThatThrownBy(() -> directory.technicianIdsIn(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
