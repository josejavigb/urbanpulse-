package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.FailedEventNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.admin.FailedEventAdminService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.delivery.DeliveryResult;
import com.urbanpulse.backend.shared.delivery.DeliveryUnavailableException;
import com.urbanpulse.backend.shared.delivery.FailedEvents.FailedEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Endpoints de los eventos fallidos (spec shared/004, criterios 13, 14 y 16). */
@WebMvcTest(FailedEventController.class)
class FailedEventControllerTest {

    private static final UUID EVENT = UUID.fromString("0b8e0000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private FailedEventAdminService service;

    @Test
    void list_returnsThePageWithoutTheEnvelope() throws Exception {
        // given: criterio 13
        when(service.page(null, 20)).thenReturn(new CursorPage<>(List.of(new FailedEvent(EVENT, "audit",
                "INCIDENT_VALIDATED", 1, 422, Instant.parse("2026-12-15T10:00:00Z"))), "siguiente"));

        // when / then
        mvc.perform(get("/api/v1/failed-events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eventId").value(EVENT.toString()))
                .andExpect(jsonPath("$.items[0].destination").value("audit"))
                .andExpect(jsonPath("$.items[0].type").value("INCIDENT_VALIDATED"))
                .andExpect(jsonPath("$.items[0].version").value(1))
                .andExpect(jsonPath("$.items[0].statusCode").value(422))
                .andExpect(jsonPath("$.items[0].failedAt").value("2026-12-15T10:00:00Z"))
                .andExpect(jsonPath("$.items[0].length()").value(6))
                .andExpect(jsonPath("$.nextPageToken").value("siguiente"));
    }

    @Test
    void list_withAPageSizeOutOfRange_returns422() throws Exception {
        mvc.perform(get("/api/v1/failed-events").param("pageSize", "101"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void resend_returnsWhetherItWasDelivered() throws Exception {
        // given: criterio 14
        when(service.resend("audit", EVENT)).thenReturn(new DeliveryResult(true, 201));

        // when / then
        mvc.perform(post("/api/v1/failed-events/audit/{eventId}:resend", EVENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivered").value(true))
                .andExpect(jsonPath("$.statusCode").value(201));
    }

    @Test
    void resend_whenTheDeliveryIsUnavailable_returns503() throws Exception {
        when(service.resend("audit", EVENT)).thenThrow(new DeliveryUnavailableException("no responde"));

        mvc.perform(post("/api/v1/failed-events/audit/{eventId}:resend", EVENT))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DELIVERY_UNAVAILABLE"));
    }

    @Test
    void resend_unknownWithoutTokenOrWithoutAdmin_returns404Or401Or403() throws Exception {
        // given: criterio 16
        UUID unauthenticated = UUID.randomUUID();
        UUID forbidden = UUID.randomUUID();
        when(service.resend("audit", EVENT)).thenThrow(new FailedEventNotFoundException());
        when(service.resend("audit", unauthenticated)).thenThrow(new UnauthenticatedException());
        when(service.resend("audit", forbidden)).thenThrow(new ForbiddenException());

        // when / then
        mvc.perform(post("/api/v1/failed-events/audit/{eventId}:resend", EVENT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FAILED_EVENT_NOT_FOUND"));
        mvc.perform(post("/api/v1/failed-events/audit/{eventId}:resend", unauthenticated))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/failed-events/audit/{eventId}:resend", forbidden))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
