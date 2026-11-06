package com.urbanpulse.backend.search;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IncidentCreatedListenerFailureIntegrationTest {

    @MockitoBean
    private CurrentUserService currentUserService;

    @MockitoBean
    private DuplicateDetectionService detectionService;

    @Autowired
    private IncidentService incidentService;

    @Autowired
    private IncidentRepository incidentRepository;

    @BeforeEach
    void setUp() {
        when(currentUserService.currentUserId()).thenReturn(1L);
    }

    @Test
    void listenerFailure_doesNotRollbackCreatedIncident() {
        doThrow(new IllegalStateException("simulated detector failure"))
                .when(detectionService).processIncidentCreated(any());

        var created = incidentService.create(new ReportIncidentCommand(
                "Incidencia con fallo de detección", null, null, 36.3, -4.7, LocationSource.GPS, 10.0));

        assertThat(incidentRepository.findById(created.id())).isPresent();
        verify(detectionService, timeout(5_000)).processIncidentCreated(any());
    }
}
