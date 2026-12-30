package com.urbanpulse.externaldata;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import com.urbanpulse.externaldata.resolution.*;
import com.urbanpulse.externaldata.geo.GeoPoint;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties="external-data.service-key=test-only-service-key")
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
class ContextResolutionControllerTest {
    @Autowired MockMvc mvc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean ContextResolver resolver;
    @Test void newRepeatConflictAndUnsupportedVersionKeepTheirStatusCodes() throws Exception {
        UUID eventId=UUID.randomUUID(),uuid=UUID.randomUUID();Instant at=Instant.parse("2026-12-30T12:00:00Z");
        when(resolver.resolve(uuid,36.72,-4.42,at)).thenReturn(new ContextResolutionResponse(uuid,1,new GeoPoint(36.72,-4.42),
                at,at,"DEGRADED",List.of(),List.of(),List.of(),List.of(),null,100));
        String body="{\"eventId\":\""+eventId+"\",\"type\":\"INCIDENT_CREATED\",\"version\":1,\"occurredAt\":\""+at+"\",\"incidentUuid\":\""+uuid
                +"\",\"data\":{\"latitude\":36.72,\"longitude\":-4.42,\"reportedAt\":\""+at+"\"}}";
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key").contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.incidentUuid").value(uuid.toString()));
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.incidentUuid").value(uuid.toString()));
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key").contentType("application/json").content(body.replace("36.72","36.73")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVENT_ID_CONFLICT"));
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key").contentType("application/json").content(body.replace("\"version\":1","\"version\":2")))
                .andExpect(status().isUnprocessableEntity());
    }
    @Test @org.junit.jupiter.api.Tag("regression")
    void missingRouteKeeps404InsteadOfBecomingAnInternalError() throws Exception {
        mvc.perform(get("/missing-resource")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(header().exists("X-Request-ID"));
    }
    @Test void internalRoutesRequireAKeyIncludingEncodedAndMatrixPaths() throws Exception {
        for(String route:new String[]{"/internal/v1/context-resolutions","/internal;x/v1/context-resolutions","/%69nternal/v1/context-resolutions"})
            mvc.perform(post(java.net.URI.create(route)).contentType("application/json").content("{}"))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SERVICE_KEY"))
                    .andExpect(header().exists("X-Request-ID"));
    }
    @Test void validationAndSyntaxAreDistinctAndNeverEchoPayload() throws Exception {
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key")
                .contentType("application/json").content("{}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key")
                .contentType("application/json").content("{not-json"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    @Test void oversizedAndWrongKeyAreDeniedBeforeResolution() throws Exception {
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","wrong").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/v1/context-resolutions").header("X-Service-Key","test-only-service-key")
                .contentType("application/json").content(" ".repeat(256*1024+1)))
                .andExpect(status().isPayloadTooLarge());
    }
}
