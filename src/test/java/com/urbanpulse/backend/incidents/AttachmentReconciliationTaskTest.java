package com.urbanpulse.backend.incidents;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.urbanpulse.backend.incidents.domain.AttachmentRepository;
import com.urbanpulse.backend.incidents.storage.AttachmentStorageSelector;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;

/** Plazos de la conciliacion (spec incidents/016, T13): se validan al crear la tarea, es decir, al arrancar. */
class AttachmentReconciliationTaskTest {

    private static final Duration UPLOAD_IN_PROGRESS_TIMEOUT = Duration.ofMinutes(2);

    @ParameterizedTest
    @ValueSource(strings = {"PT2M", "PT1M"})
    void constructor_withReconcileAfterNotAboveLease_fails(String reconcileAfter) {
        // given / when / then: revisar una reserva dentro de su plazo de intento marcaria FAILED una escritura en curso
        assertThatThrownBy(() -> new AttachmentReconciliationTask(mock(AttachmentRepository.class),
                mock(AttachmentStorageSelector.class), mock(PlatformTransactionManager.class), Clock.systemUTC(),
                UPLOAD_IN_PROGRESS_TIMEOUT, Duration.parse(reconcileAfter), Duration.ofHours(24)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reconcile-after");
    }
}
