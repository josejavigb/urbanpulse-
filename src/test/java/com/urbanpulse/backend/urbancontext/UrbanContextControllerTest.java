package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.identity.*;
import com.urbanpulse.backend.urbancontext.web.UrbanContextController;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(UrbanContextController.class)
class UrbanContextControllerTest {
    private static final String URL = "/api/v1/incidents/42/urban-context";
    private static final String BODY = "{\"externalId\":\"stop-1\",\"source\":\"BUS_STOPS\"}";
    @Autowired MockMvc mvc;
    @MockitoBean UrbanContextOperatorService contexts;
    @Test void find_operator_returnsSnapshot() throws Exception {
        when(contexts.findByIncidentId(42L)).thenReturn(snapshot());
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.incidentId").value(42))
            .andExpect(jsonPath("$.location.latitude").value(36.7213));
    }
    @Test void select_operator_returnsConfirmedSelection() throws Exception {
        var choice = new UrbanContextResponse.AssetSelection("stop-1", UrbanSource.BUS_STOPS);
        when(contexts.selectAsset(42L, choice)).thenReturn(snapshot());
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(BODY))
            .andExpect(status().isOk());
        verify(contexts).selectAsset(42L, choice);
    }
    @ParameterizedTest @ValueSource(strings = {"GET", "POST"})
    void access_noAuthentication_returns401WithoutReadingContext(String method) throws Exception {
        when(contexts.findByIncidentId(42L)).thenThrow(new UnauthenticatedException());
        when(contexts.selectAsset(anyLong(), any())).thenThrow(new UnauthenticatedException());
        var request = method.equals("GET") ? get(URL) : post(URL + ":select-asset").contentType("application/json").content(BODY);
        mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andExpect(header().exists("X-Request-ID"));
    }
    @Test
    void access_forbidden_returns403OnBothRoutes() throws Exception {
        when(contexts.findByIncidentId(42L)).thenThrow(new ForbiddenException());
        when(contexts.selectAsset(anyLong(), any())).thenThrow(new ForbiddenException());
        mvc.perform(get(URL)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(BODY))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    @Test void find_missingContext_returns404() throws Exception {
        when(contexts.findByIncidentId(42L)).thenThrow(new UrbanContextNotFoundException());
        mvc.perform(get(URL)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("URBAN_CONTEXT_NOT_FOUND"));
    }
    @Test void select_conflict_returns409() throws Exception {
        // El conflicto real y su traducción pertenecen a #85, aún pendiente de develop.
        when(contexts.selectAsset(anyLong(), any())).thenThrow(new com.urbanpulse.backend.shared.DomainException(
                org.springframework.http.HttpStatus.CONFLICT, "URBAN_CONTEXT_CONFLICT", "Conflicto de prueba") {});
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(BODY))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("URBAN_CONTEXT_CONFLICT"));
    }
    @Test void select_unknownCandidate_returns422() throws Exception {
        when(contexts.selectAsset(anyLong(), any())).thenThrow(new InvalidUrbanAssetException());
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(BODY))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_URBAN_ASSET"));
    }
    @ParameterizedTest @ValueSource(strings = {"{}", "{\"externalId\":\" \",\"source\":\"BUS_STOPS\"}"})
    void select_invalidBody_returns422(String body) throws Exception {
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content(body))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(contexts);
    }
    @Test void select_invalidJson_returns400() throws Exception {
        mvc.perform(post(URL + ":select-asset").contentType("application/json").content("{"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
    @Test void find_nonPositiveId_returns422() throws Exception {
        mvc.perform(get("/api/v1/incidents/0/urban-context")).andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(contexts);
    }
    private static UrbanContextResponse snapshot() {
        return new UrbanContextResponse(42L, new com.urbanpulse.backend.shared.geo.GeoPoint(36.7213,-4.4214),
            Instant.EPOCH, Instant.EPOCH, ContextQuality.UNAVAILABLE, List.of(), List.of(), List.of(), List.of(), null, 100);
    }
}
