package com.urbanpulse.externaldata.refresh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.urbanpulse.externaldata.ExternalSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class RefreshSchedulerTest {
    @Test
    void failuresAdvanceLastCheckWithoutClaimingAnotherSuccessAndSkippedCyclesDoNotCount() {
        var municipal = mock(MunicipalRefreshCoordinator.class);
        var aemet = mock(AemetRefreshCoordinator.class);
        when(aemet.refresh(any(), any(), any())).thenReturn(
                new AemetRefreshCoordinator.Outcome(AemetRefreshCoordinator.Result.UPDATED, 0, 200),
                new AemetRefreshCoordinator.Outcome(AemetRefreshCoordinator.Result.FAILED, 0, 503),
                new AemetRefreshCoordinator.Outcome(AemetRefreshCoordinator.Result.SKIPPED, 0, 0));
        var clock = mock(java.time.Clock.class);
        when(clock.instant()).thenReturn(java.time.Instant.ofEpochSecond(100), java.time.Instant.ofEpochSecond(200));
        var meters = new SimpleMeterRegistry();
        var scheduler = new RefreshScheduler(municipal, aemet, RefreshSettings.defaults(false, true, "test-key"), meters, clock);
        var success = meters.get("external_data.source.last_success_timestamp_seconds").tag("source", "AEMET").gauge();
        var checked = meters.get("external_data.source.last_check_timestamp_seconds").tag("source", "AEMET").gauge();
        assertThat(success.value()).isNaN();
        scheduler.refresh();
        assertThat(success.value()).isEqualTo(100);
        scheduler.refresh();
        scheduler.refresh();
        assertThat(checked.value()).isEqualTo(200);
        assertThat(success.value()).isEqualTo(100);
        verify(clock, times(2)).instant();
    }
    @Test
    void disabledProvidersNeverPerformWork() {
        var municipal = mock(MunicipalRefreshCoordinator.class);
        var aemet = mock(AemetRefreshCoordinator.class);
        var scheduler = new RefreshScheduler(municipal, aemet, RefreshSettings.disabled(), new SimpleMeterRegistry());
        scheduler.refresh();
        verifyNoInteractions(municipal, aemet);
    }

    @Test
    void failedSourceDoesNotPreventTheOthersAndMetricsHaveOnlyBoundedTags() {
        var municipal = mock(MunicipalRefreshCoordinator.class);
        var aemet = mock(AemetRefreshCoordinator.class);
        var settings = RefreshSettings.defaults(true, false, "");
        when(municipal.refresh(eq(ExternalSource.NEIGHBOURHOODS), any(), any())).thenThrow(new IllegalStateException("private URL/key"));
        when(municipal.refresh(eq(ExternalSource.DISTRICTS), any(), any())).thenReturn(MunicipalRefreshCoordinator.Result.UPDATED);
        when(municipal.refresh(eq(ExternalSource.BUS_STOPS), any(), any())).thenReturn(MunicipalRefreshCoordinator.Result.SKIPPED);
        var meters = new SimpleMeterRegistry();
        new RefreshScheduler(municipal, aemet, settings, meters).refresh();
        verify(municipal).refresh(eq(ExternalSource.BUS_STOPS), any(), any());
        verifyNoInteractions(aemet);
        assertThat(meters.get("external_data.refresh").tag("source", "NEIGHBOURHOODS").tag("outcome", "FAILED").timer().count()).isEqualTo(1);
        assertThat(meters.getMeters()).allSatisfy(m -> assertThat(m.getId().getTags()).allSatisfy(t -> assertThat(t.getKey()).isIn("source", "outcome")));
    }

    @Test
    void enabledWeatherUsesTheConfiguredSingleStationAndNeverLogsTheKey() {
        var municipal = mock(MunicipalRefreshCoordinator.class);
        var aemet = mock(AemetRefreshCoordinator.class);
        var settings = RefreshSettings.defaults(false, true, "test-secret");
        when(aemet.refresh(any(), any(), any())).thenReturn(new AemetRefreshCoordinator.Outcome(AemetRefreshCoordinator.Result.UPDATED, 2, 200));
        var meters = new SimpleMeterRegistry();
        new RefreshScheduler(municipal, aemet, settings, meters).refresh();
        verify(aemet).refresh(eq(java.util.List.of("6175X")), eq("test-secret"), any());
        verifyNoInteractions(municipal);
        assertThat(settings.toString()).doesNotContain("test-secret");
        assertThat(meters.get("external_data.weather.rejected_rows").counter().count()).isEqualTo(2);
    }
}
