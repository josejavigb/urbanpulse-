package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.incidents.IncidentPriority;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.lifecycle.IncidentAssigned;
import com.urbanpulse.backend.lifecycle.IncidentPriorityChanged;
import com.urbanpulse.backend.lifecycle.IncidentStatusChanged;
import com.urbanpulse.backend.search.domain.IncidentFactWriter;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class IncidentFactsProjectorTest {

    private static final Instant AT = Instant.parse("2026-12-18T10:00:00Z");

    private final IncidentFactWriter writer = mock(IncidentFactWriter.class);
    private final IncidentFactsProjector projector = new IncidentFactsProjector(writer);

    @Test
    void incidentCreated_writesCategoryAndCreationDate() {
        projector.on(new IncidentCreated(7L, 36.7, -4.4, AT, UUID.randomUUID(), 3L));

        verify(writer).created(7L, 3L, AT);
        verifyNoMoreInteractions(writer);
    }

    @Test
    void incidentCreated_withoutCategory_stillCreatesTheRow() {
        projector.on(new IncidentCreated(7L, 36.7, -4.4, AT, null, null));

        verify(writer).created(7L, null, AT);
    }

    @Test
    void statusChanged_writesTheTargetStatusAtItsInstant() {
        projector.on(new IncidentStatusChanged(7L, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED, 5L, AT));

        verify(writer).status(7L, IncidentStatus.RESOLVED, AT);
        verifyNoMoreInteractions(writer);
    }

    @Test
    void statusChanged_bySystemWithoutActor_isAppliedTheSame() {
        projector.on(new IncidentStatusChanged(7L, IncidentStatus.RESOLVED, IncidentStatus.CLOSED, null, AT));

        verify(writer).status(7L, IncidentStatus.CLOSED, AT);
    }

    @Test
    void priorityChanged_writesTheNewPriority() {
        projector.on(new IncidentPriorityChanged(7L, null, IncidentPriority.HIGH, 5L, AT));

        verify(writer).priority(7L, IncidentPriority.HIGH, AT);
        verifyNoMoreInteractions(writer);
    }

    @Test
    void assigned_writesOnlyTheDepartment() {
        projector.on(new IncidentAssigned(7L, 4L, AT, 9L, null));

        verify(writer).department(7L, 4L, AT);
        verifyNoMoreInteractions(writer);
    }
}
