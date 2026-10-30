package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.lifecycle.NotificationPreferenceResponse;
import com.urbanpulse.backend.lifecycle.NotificationPreferenceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contrato web de la preferencia de correo (spec lifecycle/005, criterio 5): ruta, cuerpo, respuestas y ProblemDetail.
 * El servicio esta simulado, asi que el 401 solo prueba como se traduce UnauthenticatedException; el 401 real lo
 * prueba NotificationPreferenceControllerAuthenticationTest.
 */
@WebMvcTest(NotificationPreferenceController.class)
class NotificationPreferenceControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NotificationPreferenceService preferenceService;

    @Test
    void get_returns200WithTheValue() throws Exception {
        // given
        when(preferenceService.findMine()).thenReturn(new NotificationPreferenceResponse(false));

        // when / then
        mvc.perform(get("/api/v1/notification-preferences"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(false));
    }

    @Test
    void put_withValue_returns200WithTheSameBody() throws Exception {
        // given
        when(preferenceService.updateMine(true)).thenReturn(new NotificationPreferenceResponse(true));

        // when / then
        mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(true));

        verify(preferenceService).updateMine(true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"emailEnabled\": null}"})
    void put_withoutEmailEnabled_returns422WithoutCallingTheService(String body) throws Exception {
        // when / then
        mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("emailEnabled"));

        verifyNoInteractions(preferenceService);
    }

    @Test
    void put_withMalformedJson_returns400WithoutCallingTheService() throws Exception {
        // when / then
        mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(preferenceService);
    }

    @Test
    void getAndPut_withoutSession_return401() throws Exception {
        // given
        when(preferenceService.findMine()).thenThrow(new UnauthenticatedException());
        when(preferenceService.updateMine(true)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/notification-preferences"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\": true}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
}
