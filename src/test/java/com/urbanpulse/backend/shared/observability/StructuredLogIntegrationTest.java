package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.incidents.IncidentService;
import com.urbanpulse.backend.incidents.LocationSource;
import com.urbanpulse.backend.incidents.ReportIncidentCommand;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Con el perfil perf, cada línea de log es un JSON con el requestId de su petición (spec shared/001, criterio 6;
 * RQ-04 del DD-007). La petición que escribe la línea es la de un ciudadano que pide la incidencia de otro: el servicio
 * deja un aviso de acceso denegado. El contexto se cierra al terminar, para que no se reutilice: el siguiente contexto
 * que arranque vuelve a configurar los logs en texto. El texto por defecto lo comprueba ApiExceptionHandlerTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("perf")
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class StructuredLogIntegrationTest {

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private IncidentService incidents;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void logLine_ofARequest_isJsonWithItsRequestId(CapturedOutput output) throws Exception {
        // given: la incidencia de otro ciudadano
        when(currentUserService.currentUserId()).thenReturn(910_001L);
        long id = incidents.create(new ReportIncidentCommand(
                "Ajena", null, null, 36.7196, -4.4214, LocationSource.MAP, null)).id();
        when(currentUserService.currentUserId()).thenReturn(910_002L);
        when(currentUserService.currentUserRoles()).thenReturn(Set.of(Role.CITIZEN));
        String requestId = "req-json-" + UUID.randomUUID();

        // when
        mvc.perform(get("/api/v1/incidents/{id}", id).header("X-Request-ID", requestId))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Request-ID", requestId));

        // then: la línea del aviso es JSON y lleva el requestId de la petición
        String line = output.getAll().lines()
                .filter(candidate -> candidate.contains("Acceso denegado a la incidencia " + id))
                .findFirst().orElseThrow();
        JsonNode entry = json.readTree(line);
        assertThat(entry.path("message").asText()).contains("Acceso denegado a la incidencia " + id);
        assertThat(entry.path("log").path("level").asText()).isEqualTo("WARN");
        assertThat(entry.path("requestId").asText()).isEqualTo(requestId);
    }
}
