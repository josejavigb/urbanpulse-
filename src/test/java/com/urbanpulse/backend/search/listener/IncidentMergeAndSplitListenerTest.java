package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentReportSplit;
import com.urbanpulse.backend.incidents.IncidentResponse;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.IncidentsMerged;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.search.DuplicateDetectionService;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unir y separar en los candidatos y el panel (spec search/016, criterios 8 a 11). */
@ExtendWith(MockitoExtension.class)
class IncidentMergeAndSplitListenerTest {

    private static final Instant AT = Instant.parse("2026-12-29T18:00:00Z");

    @Mock private DuplicateDetectionService detection;
    @Mock private IncidentFactWriter writer;
    @Mock private IncidentService incidentService;

    @InjectMocks
    private IncidentMergeAndSplitListener listener;

    @Test
    void merged_closesTheAbsorbedCandidatesAndMovesItsReports() {
        listener.on(new IncidentsMerged(41L, UUID.randomUUID(), 42L, UUID.randomUUID(), 7L, AT));

        verify(detection).closeCandidatesOf(42L);
        verify(writer).merged(41L, 42L, AT);
    }

    @Test
    void split_countsTheNewIncidentAndLooksForItsDuplicatesWithoutTheOrigin() {
        UUID newUuid = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-20T10:00:00Z");
        when(incidentService.findById(50L)).thenReturn(new IncidentResponse(50L, newUuid, 9L, "Banco roto", null, 3L,
                36.72, -4.42, LocationSource.GPS, 10.0, null, IncidentStatus.REPORTED, IncidentPriority.LOW,
                createdAt, AT));

        listener.on(new IncidentReportSplit(41L, UUID.randomUUID(), 50L, newUuid, 60L, 9L, 7L, AT));

        verify(writer).split(41L, 50L, 3L, createdAt, IncidentStatus.REPORTED, IncidentPriority.LOW, AT);
        ArgumentCaptor<IncidentCreated> incident = ArgumentCaptor.forClass(IncidentCreated.class);
        verify(detection).processSplitIncident(incident.capture(), eq(41L));
        assertThat(incident.getValue()).isEqualTo(new IncidentCreated(50L, 36.72, -4.42, createdAt, newUuid, 3L));
    }
}
