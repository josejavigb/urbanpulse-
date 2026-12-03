package com.urbanpulse.backend.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.User;
import com.urbanpulse.backend.identity.domain.UserDepartmentName;
import com.urbanpulse.backend.identity.domain.UserDepartmentRepository;
import com.urbanpulse.backend.identity.domain.UserRepository;
import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

/** El listado de técnicos y los departamentos del perfil (spec identity/011, criterios 13 y 14). */
class TechnicianQueryServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final UserDepartmentRepository memberships = mock(UserDepartmentRepository.class);
    private final CurrentUserService currentUser = mock(CurrentUserService.class);
    private final TechnicianQueryService service = new TechnicianQueryService(users, memberships, currentUser);

    @Test
    @SuppressWarnings("unchecked")
    void findTechnicians_readsTheDepartmentsOfTheWholePageInOneQuery() {
        // given: dos técnicos en la página
        User a = user(1L, Role.TECHNICIAN);
        User b = user(2L, Role.TECHNICIAN);
        when(users.findBy(any(Specification.class), any())).thenReturn(List.of(a, b));
        when(memberships.findActiveDepartmentNames(anyCollection(), any())).thenReturn(List.of(
                new UserDepartmentName(1L, 4L, "Movilidad"), new UserDepartmentName(1L, 6L, "Vía pública")));

        // when
        CursorPage<TechnicianQueryService.TechnicianView> page = service.findTechnicians(20, null);

        // then: una sola consulta para toda la página, y quien no tiene ninguno sale con la lista vacía
        verify(memberships, times(1)).findActiveDepartmentNames(List.of(1L, 2L), Role.TECHNICIAN);
        assertThat(page.items()).extracting(view -> view.departments().size()).containsExactly(2, 0);
        verify(currentUser).requireAnyRole(Role.ADMIN);
    }

    @Test
    @SuppressWarnings("unchecked")
    void findTechnicians_withAnEmptyPage_doesNotQueryDepartments() {
        // given
        when(users.findBy(any(Specification.class), any())).thenReturn(List.of());

        // when
        CursorPage<TechnicianQueryService.TechnicianView> page = service.findTechnicians(20, null);

        // then
        assertThat(page.items()).isEmpty();
        verifyNoInteractions(memberships);
    }

    @Test
    void departmentsOf_aUserWhoIsNotATechnician_isEmptyWithoutQuerying() {
        // when / then: criterio 14
        assertThat(service.departmentsOf(user(3L, Role.OPERATOR))).isEmpty();
        verifyNoInteractions(memberships);
    }

    private static User user(long id, Role role) {
        User user = User.register("persona" + id + "@ejemplo.es", "hash", "Persona " + id, role, Instant.now());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
