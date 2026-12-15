package com.urbanpulse.backend.incidents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.util.unit.DataSize;

import com.urbanpulse.backend.incidents.domain.AttachmentRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Cuotas de adjuntos por incidencia y por usuario y dia (spec incidents/016, criterio 8). */
@ExtendWith(MockitoExtension.class)
class AttachmentQuotaTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
    private static final long INCIDENT = 42L;
    private static final long USER = 7L;
    private static final int MAX_PER_INCIDENT = 10;
    private static final DataSize MAX_BYTES_PER_DAY = DataSize.ofMegabytes(200);

    @Mock
    private AttachmentRepository attachmentRepository;

    private AttachmentQuota quota;

    @BeforeEach
    void setUp() {
        quota = new AttachmentQuota(attachmentRepository, MAX_PER_INCIDENT, MAX_BYTES_PER_DAY,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void require_belowLimits_passes() {
        // given: nueve adjuntos en la incidencia y el usuario a un byte del limite diario tras sumar el nuevo
        when(attachmentRepository.countByIncidentIdAndStatusIn(eq(INCIDENT), any())).thenReturn(9L);
        when(attachmentRepository.sumSizeBytesSince(eq(USER), any(), any()))
                .thenReturn(MAX_BYTES_PER_DAY.toBytes() - 1_000L);

        // when / then: 9 < 10 y llegar justo al limite diario no lo supera
        assertThatCode(() -> quota.require(INCIDENT, USER, 1_000L)).doesNotThrowAnyException();
    }

    @Test
    void require_atMaxPerIncident_throws422() {
        // given: la incidencia ya tiene el maximo
        when(attachmentRepository.countByIncidentIdAndStatusIn(eq(INCIDENT), any()))
                .thenReturn((long) MAX_PER_INCIDENT);

        // when
        AttachmentQuotaExceededException exception = catchThrowableOfType(
                () -> quota.require(INCIDENT, USER, 1_000L), AttachmentQuotaExceededException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        assertThat(exception.status().value()).isEqualTo(422);
    }

    @Test
    void require_overDailyBytes_throws422() {
        // given: el usuario lleva casi todo el limite diario y el fichero nuevo lo supera por un byte
        when(attachmentRepository.countByIncidentIdAndStatusIn(eq(INCIDENT), any())).thenReturn(0L);
        when(attachmentRepository.sumSizeBytesSince(eq(USER), any(), any()))
                .thenReturn(MAX_BYTES_PER_DAY.toBytes() - 1_000L);

        // when
        AttachmentQuotaExceededException exception = catchThrowableOfType(
                () -> quota.require(INCIDENT, USER, 1_001L), AttachmentQuotaExceededException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("ATTACHMENT_QUOTA_EXCEEDED");
        assertThat(exception.status().value()).isEqualTo(422);
    }

    @Test
    @SuppressWarnings("unchecked")
    void require_countsOnlyAvailableAndPending() {
        // given
        when(attachmentRepository.countByIncidentIdAndStatusIn(eq(INCIDENT), any())).thenReturn(0L);
        when(attachmentRepository.sumSizeBytesSince(eq(USER), any(), any())).thenReturn(0L);

        // when
        quota.require(INCIDENT, USER, 1_000L);

        // then: las dos consultas cuentan AVAILABLE y PENDING (FAILED y EXPIRED no), y la suma mira las ultimas 24 h
        ArgumentCaptor<Collection<AttachmentStatus>> countStatuses = ArgumentCaptor.forClass(Collection.class);
        verify(attachmentRepository).countByIncidentIdAndStatusIn(eq(INCIDENT), countStatuses.capture());
        assertThat(countStatuses.getValue()).containsExactlyInAnyOrder(AttachmentStatus.AVAILABLE,
                AttachmentStatus.PENDING);
        ArgumentCaptor<Collection<AttachmentStatus>> sumStatuses = ArgumentCaptor.forClass(Collection.class);
        ArgumentCaptor<Instant> since = ArgumentCaptor.forClass(Instant.class);
        verify(attachmentRepository).sumSizeBytesSince(eq(USER), since.capture(), sumStatuses.capture());
        assertThat(sumStatuses.getValue()).containsExactlyInAnyOrder(AttachmentStatus.AVAILABLE,
                AttachmentStatus.PENDING);
        assertThat(since.getValue()).isEqualTo(NOW.minusSeconds(24 * 3600));
    }
}
