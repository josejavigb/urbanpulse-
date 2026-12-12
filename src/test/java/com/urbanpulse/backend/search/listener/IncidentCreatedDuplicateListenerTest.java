package com.urbanpulse.backend.search.listener;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.search.DuplicateDetectionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class IncidentCreatedDuplicateListenerTest {

    @Mock
    private DuplicateDetectionService service;

    @InjectMocks
    private IncidentCreatedDuplicateListener listener;

    @Test
    void on_incidentCreated_delegatesToDetectionService() {
        IncidentCreated event = new IncidentCreated(42L, 36.7196, -4.4214,
                Instant.parse("2026-10-30T10:00:00Z"), UUID.randomUUID(), null);

        listener.on(event);

        verify(service).processIncidentCreated(event);
    }
}
