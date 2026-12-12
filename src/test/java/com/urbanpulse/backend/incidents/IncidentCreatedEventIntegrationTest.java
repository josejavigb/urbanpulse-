package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Publicación de IncidentCreated contra un PostgreSQL real. Sin @Transactional en la clase:
 * cada llamada al servicio confirma su transacción, y un listener AFTER_COMMIT de prueba
 * demuestra qué eventos llegan realmente a los consumidores.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, IncidentCreatedEventIntegrationTest.RecordingListener.class})
@RecordApplicationEvents
class IncidentCreatedEventIntegrationTest {

    // Sin token, el usuario actual se simula como en el resto de tests de P2 (spec identity/003)
    @MockitoBean
    private CurrentUserService currentUserService;

    @BeforeEach
    void simulateCurrentUser() {
        when(currentUserService.currentUserId()).thenReturn(1L);
    }

    @Autowired
    private IncidentService service;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RecordingListener listener;

    @BeforeEach
    void clearListener() {
        listener.received().clear();
    }

    @Test
    void create_publishesExactlyOneIncidentCreated() {
        // given
        ReportIncidentCommand command = gpsCommand();

        // when
        IncidentResponse response = service.create(command);

        // then
        List<IncidentCreated> published = events.stream(IncidentCreated.class).toList();
        assertThat(published).hasSize(1);
        IncidentCreated event = published.get(0);
        assertThat(response.id()).isNotNull();
        assertThat(event.incidentId()).isEqualTo(response.id());
        // Criterio 6 (spec incidents/015): el evento lleva el mismo uuid que la respuesta y que la fila guardada
        assertThat(event.incidentUuid()).isNotNull()
                .isEqualTo(response.uuid())
                .isEqualTo(incidentRepository.findById(response.id()).orElseThrow().getUuid());
        assertThat(event.latitude()).isEqualTo(response.latitude());
        assertThat(event.longitude()).isEqualTo(response.longitude());
        assertThat(event.createdAt()).isEqualTo(response.createdAt());
        assertThat(event.categoryId()).isNull();
    }

    @Test
    void create_whenCommitted_afterCommitListenerGetsEvent() {
        // given
        ReportIncidentCommand command = gpsCommand();

        // when
        IncidentResponse response = service.create(command);

        // then
        assertThat(listener.received()).hasSize(1);
        assertThat(listener.received().get(0).incidentId()).isEqualTo(response.id());
    }

    @Test
    void create_whenTransactionRollsBack_afterCommitListenerGetsNothing() {
        // given
        ReportIncidentCommand command = gpsCommand();

        // when
        // El rollback se fuerza desde una transacción externa: si fallara el propio guardado
        // no se publicaría ningún evento y la prueba no demostraría nada sobre AFTER_COMMIT.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.create(command);
            status.setRollbackOnly();
        });

        // then
        assertThat(events.stream(IncidentCreated.class).count()).isEqualTo(1);
        assertThat(listener.received()).isEmpty();
    }

    private ReportIncidentCommand gpsCommand() {
        return new ReportIncidentCommand(
                "Farola apagada", "Calle Larios", null, 36.7196, -4.4214, LocationSource.GPS, 12.5);
    }

    @TestConfiguration
    static class RecordingListener {

        private final List<IncidentCreated> received = new CopyOnWriteArrayList<>();

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        void on(IncidentCreated event) {
            received.add(event);
        }

        List<IncidentCreated> received() {
            return received;
        }
    }
}
