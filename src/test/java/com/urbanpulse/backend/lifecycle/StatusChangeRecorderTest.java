package com.urbanpulse.backend.lifecycle;

import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.domain.StatusChange;
import com.urbanpulse.backend.lifecycle.domain.StatusChangeRepository;
import com.urbanpulse.backend.lifecycle.metrics.StatusChangeMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** El único sitio que guarda un StatusChange (spec lifecycle/023, criterio 29). */
@ExtendWith(MockitoExtension.class)
class StatusChangeRecorderTest {

    private static final Instant NOW = Instant.parse("2026-10-30T10:00:00Z");

    @Mock
    private StatusChangeRepository repository;

    @Mock
    private StatusChangeMetrics metrics;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private StatusChangeRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new StatusChangeRecorder(repository, metrics, eventPublisher);
    }

    @Test
    void record_whenTheStatusChanges_savesCountsAndPublishesItsEvent() {
        // given
        StatusChange change = change(IncidentStatus.REPORTED, IncidentStatus.VALIDATED);
        when(repository.save(change)).thenReturn(change);

        // when
        StatusChange saved = recorder.record(change);

        // then
        assertThat(saved).isSameAs(change);
        InOrder order = inOrder(repository, metrics, eventPublisher);
        order.verify(repository).save(change);
        order.verify(metrics).countAfterCommit(IncidentStatus.VALIDATED);
        order.verify(eventPublisher).publishEvent(new IncidentStatusChanged(42L, IncidentStatus.REPORTED,
                IncidentStatus.VALIDATED, 7L, NOW));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentStatus.class, names = {"REPORTED", "ASSIGNED"})
    void record_whenTheStatusStaysTheSame_countsItWithoutEvent(IncidentStatus status) {
        // given: pedir información y reasignar
        StatusChange change = change(status, status);
        when(repository.save(change)).thenReturn(change);

        // when
        recorder.record(change);

        // then
        verify(metrics).countAfterCommit(status);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void record_whenTheSaveFails_neitherCountsNorPublishes() {
        // given
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("x"));

        // when
        Throwable thrown = catchThrowable(() -> recorder.record(change(IncidentStatus.REPORTED, IncidentStatus.VALIDATED)));

        // then
        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(metrics, eventPublisher);
    }

    private static StatusChange change(IncidentStatus from, IncidentStatus to) {
        return StatusChange.record(42L, 7L, from, to, "Datos completos", NOW);
    }
}
