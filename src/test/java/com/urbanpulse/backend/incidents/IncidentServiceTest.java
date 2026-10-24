package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.incidents.domain.Incident;
import com.urbanpulse.backend.incidents.domain.IncidentRepository;
import com.urbanpulse.backend.incidents.web.IncidentCreateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    @Mock
    private IncidentRepository repository;

    @Test
    void findById_withUnknownId_throwsIncidentNotFound() {
        // given
        IncidentService service = new IncidentService(repository);
        when(repository.findById(99L)).thenReturn(Optional.empty());

        // when
        IncidentNotFoundException exception =
                catchThrowableOfType(() -> service.findById(99L), IncidentNotFoundException.class);

        // then
        assertThat(exception).isNotNull();
        assertThat(exception.code()).isEqualTo("INCIDENT_NOT_FOUND");
        assertThat(exception.getMessage()).contains("99");
    }

    @Test
    void findById_withExistingId_returnsResponse() {
        // given
        IncidentService service = new IncidentService(repository);
        Instant reportedAt = Instant.parse("2026-10-24T09:30:00Z");
        Incident incident = Incident.report(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214, reportedAt);
        when(repository.findById(1L)).thenReturn(Optional.of(incident));

        // when
        IncidentResponse response = service.findById(1L);

        // then
        assertThat(response.title()).isEqualTo("Farola apagada");
        assertThat(response.description()).isEqualTo("Calle Larios");
        assertThat(response.category()).isEqualTo("alumbrado");
        assertThat(response.latitude()).isEqualTo(36.7196);
        assertThat(response.longitude()).isEqualTo(-4.4214);
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(response.createdAt()).isEqualTo(reportedAt);
        assertThat(response.updatedAt()).isEqualTo(reportedAt);
    }

    @Test
    void create_withValidRequest_savesReportedIncident() {
        // given
        IncidentService service = new IncidentService(repository);
        when(repository.save(any(Incident.class))).thenAnswer(invocation -> invocation.getArgument(0));
        IncidentCreateRequest request = new IncidentCreateRequest(
                "Farola apagada", "Calle Larios", "alumbrado", 36.7196, -4.4214);

        // when
        IncidentResponse response = service.create(request);

        // then
        ArgumentCaptor<Incident> captor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(captor.capture());
        Incident saved = captor.getValue();
        assertThat(saved.getTitle()).isEqualTo("Farola apagada");
        assertThat(saved.getDescription()).isEqualTo("Calle Larios");
        assertThat(saved.getCategory()).isEqualTo("alumbrado");
        assertThat(saved.getLatitude()).isEqualTo(36.7196);
        assertThat(saved.getLongitude()).isEqualTo(-4.4214);
        assertThat(saved.getStatus()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(saved.getCreatedAt()).isNotNull();

        assertThat(response.title()).isEqualTo(saved.getTitle());
        assertThat(response.status()).isEqualTo(IncidentStatus.REPORTED);
        assertThat(response.createdAt()).isEqualTo(saved.getCreatedAt());
    }
}
