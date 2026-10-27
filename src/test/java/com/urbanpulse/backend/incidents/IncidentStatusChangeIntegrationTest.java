package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Cambio de estado contra un PostgreSQL real. Sin @Transactional en la clase:
 * cada llamada al servicio confirma su transacción, así se prueba la persistencia de verdad.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentStatusChangeIntegrationTest {

    // Sin token, el usuario actual se simula como en el resto de tests de P2 (spec identity/003)
    @MockitoBean
    private CurrentUserService currentUserService;

    @BeforeEach
    void simulateCurrentUser() {
        when(currentUserService.currentUserId()).thenReturn(1L);
    }

    @Autowired
    private IncidentService service;

    @Test
    void changeStatus_fromReportedToValidated_persistsNewStatus() {
        // given
        IncidentResponse created = service.create(
                new ReportIncidentCommand(
                        "Farola apagada", "Calle Larios", null, 36.7196, -4.4214, LocationSource.MAP, null));

        // when
        IncidentStatusTransition result = service.changeStatus(created.id(), IncidentStatus.VALIDATED);

        // then
        assertThat(result.fromStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(result.incident().status()).isEqualTo(IncidentStatus.VALIDATED);

        IncidentResponse reloaded = service.findById(created.id());
        assertThat(reloaded.status()).isEqualTo(IncidentStatus.VALIDATED);
        assertThat(reloaded.updatedAt()).isEqualTo(result.incident().updatedAt());
        assertThat(reloaded.createdAt()).isEqualTo(created.createdAt());
    }

    @Test
    void changeStatus_withInvalidTransition_persistsNothing() {
        // given
        IncidentResponse created = service.create(
                new ReportIncidentCommand(
                        "Farola apagada", "Calle Larios", null, 36.7196, -4.4214, LocationSource.MAP, null));

        // when / then
        assertThatThrownBy(() -> service.changeStatus(created.id(), IncidentStatus.CLOSED))
                .isInstanceOf(InvalidStatusTransitionException.class);

        IncidentResponse reloaded = service.findById(created.id());
        assertThat(reloaded.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(reloaded.updatedAt()).isEqualTo(created.updatedAt());
    }
}
