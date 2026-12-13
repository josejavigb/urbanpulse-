package com.urbanpulse.backend.lifecycle.web;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.lifecycle.InvalidNotificationFilterException;
import com.urbanpulse.backend.lifecycle.NotificationNotFoundException;
import com.urbanpulse.backend.lifecycle.NotificationResponse;
import com.urbanpulse.backend.lifecycle.NotificationService;
import com.urbanpulse.backend.lifecycle.UnreadNotificationCountResponse;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contrato web de las notificaciones (spec lifecycle/003): rutas, parámetros, respuestas y ProblemDetail. Aquí el
 * servicio está simulado, así que el 401 solo prueba cómo se traduce UnauthenticatedException. El 401 real, con el
 * CurrentUserService de verdad y sin token, lo prueba NotificationControllerAuthenticationTest.
 */
@WebMvcTest(NotificationController.class)
class NotificationControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-29T10:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NotificationService notificationService;

    @Test
    void listMine_withDefaults_passesPageSize20AndNullToken() throws Exception {
        // given (criterio 6)
        when(notificationService.findMine(20, null, null, null)).thenReturn(new CursorPage<>(List.of(notification(false)), null));

        // when / then
        mvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5))
                .andExpect(jsonPath("$.items[0].incidentId").value(42))
                .andExpect(jsonPath("$.items[0].message").value("Tu incidencia «Farola apagada» está validada."))
                .andExpect(jsonPath("$.items[0].read").value(false))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-10-29T10:00:00Z"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());

        verify(notificationService).findMine(20, null, null, null);
    }

    @Test
    void listMine_withPageSizeAndToken_passesThem() throws Exception {
        // given
        when(notificationService.findMine(5, "abc", null, null)).thenReturn(new CursorPage<>(List.of(notification(false)), "def"));

        // when / then
        mvc.perform(get("/api/v1/notifications?pageSize=5&pageToken=abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextPageToken").value("def"));

        verify(notificationService).findMine(5, "abc", null, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void listMine_withInvalidPageSize_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/notifications?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(notificationService);
    }

    @Test
    void listMine_withCreationDays_passesThemAsLocalDates() throws Exception {
        // given (spec lifecycle/019)
        LocalDate from = LocalDate.of(2026, 12, 6);
        LocalDate to = LocalDate.of(2026, 12, 7);
        when(notificationService.findMine(20, "abc", from, to))
                .thenReturn(new CursorPage<>(List.of(notification(false)), null));

        // when / then
        mvc.perform(get("/api/v1/notifications?createdFrom=2026-12-06&createdTo=2026-12-07&pageToken=abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(5));

        verify(notificationService).findMine(20, "abc", from, to);
    }

    @ParameterizedTest
    @ValueSource(strings = {"createdFrom=2026-13-01", "createdTo=ayer", "createdFrom=2026-12-07T10:00:00Z"})
    void listMine_withUnparsableDate_returns400WithoutCallingService(String query) throws Exception {
        // when / then (spec lifecycle/019, criterio 8)
        mvc.perform(get("/api/v1/notifications?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(notificationService);
    }

    @Test
    void listMine_withFromAfterTo_returns422() throws Exception {
        // given (spec lifecycle/019, criterio 7): lo decide el servicio
        when(notificationService.findMine(20, null, LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 6)))
                .thenThrow(new InvalidNotificationFilterException("createdFrom",
                        "createdFrom no puede ser posterior a createdTo"));

        // when / then
        mvc.perform(get("/api/v1/notifications?createdFrom=2026-12-07&createdTo=2026-12-06"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("createdFrom"))
                .andExpect(jsonPath("$.errors[0].message").value("createdFrom no puede ser posterior a createdTo"));
    }

    @Test
    void listMine_withUndecodableToken_returns400() throws Exception {
        // given
        when(notificationService.findMine(20, "%%%", null, null)).thenThrow(new PageCursor.InvalidPageTokenException("%%%"));

        // when / then
        mvc.perform(get("/api/v1/notifications").param("pageToken", "%%%"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @Test
    void listMine_whenServiceSaysUnauthenticated_returns401() throws Exception {
        // given
        when(notificationService.findMine(20, null, null, null)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void markRead_ownNotification_returns200WithIt() throws Exception {
        // given (criterio 7)
        when(notificationService.markRead(5L)).thenReturn(notification(true));

        // when / then
        mvc.perform(post("/api/v1/notifications/5:read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.read").value(true));

        verify(notificationService).markRead(5L);
    }

    @Test
    void markRead_missingOrOthersNotification_returns404() throws Exception {
        // given
        when(notificationService.markRead(5L)).thenThrow(new NotificationNotFoundException(5L));

        // when / then
        mvc.perform(post("/api/v1/notifications/5:read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
    }

    @Test
    void markRead_whenServiceSaysUnauthenticated_returns401() throws Exception {
        // given
        when(notificationService.markRead(5L)).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(post("/api/v1/notifications/5:read"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void countMyUnread_returns200WithTheCount() throws Exception {
        // given (spec lifecycle/009, criterio 1): la ruta no choca con /{id}:read
        when(notificationService.countMyUnread()).thenReturn(new UnreadNotificationCountResponse(3L));

        // when / then
        mvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(3));

        verify(notificationService).countMyUnread();
    }

    @Test
    void countMyUnread_whenServiceSaysUnauthenticated_returns401() throws Exception {
        // given
        when(notificationService.countMyUnread()).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private static NotificationResponse notification(boolean read) {
        return new NotificationResponse(5L, 42L, "Tu incidencia «Farola apagada» está validada.", read, NOW);
    }
}
