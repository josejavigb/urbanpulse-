package com.urbanpulse.backend.identity.web;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.UnauthenticatedException;
import com.urbanpulse.backend.identity.audit.AuditLog;
import com.urbanpulse.backend.identity.audit.AuditLogQueryService;
import com.urbanpulse.backend.shared.CursorPage;
import com.urbanpulse.backend.shared.PageCursor;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuditLogController.class)
class AuditLogControllerTest {

    private static final String PATH = "/api/v1/audit-logs";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuditLogQueryService auditLog;

    @Test
    void find_returnsEntriesAndNextPageToken() throws Exception {
        // given
        when(auditLog.find(null, null, null, null, null, 20, null))
                .thenReturn(new CursorPage<>(List.of(entry(9L)), "siguiente"));
        when(auditLog.actorNames(List.of(7L))).thenReturn(Map.of(7L, "Ana Admin"));

        // when / then
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(9))
                .andExpect(jsonPath("$.items[0].occurredAt").value("2026-10-28T10:00:00Z"))
                .andExpect(jsonPath("$.items[0].actorId").value(7))
                .andExpect(jsonPath("$.items[0].actorName").value("Ana Admin"))
                .andExpect(jsonPath("$.items[0].action").value("CATEGORY_UPDATED"))
                .andExpect(jsonPath("$.items[0].resourceType").value("CATEGORY"))
                .andExpect(jsonPath("$.items[0].resourceId").value(3))
                .andExpect(jsonPath("$.items[0].detail").value("Nombre: 'A' → 'B'"))
                .andExpect(jsonPath("$.nextPageToken").value("siguiente"));
    }

    @Test
    void find_withIncident_returnsExactlyTheEntryFields() throws Exception {
        // given: spec frontend/022
        AuditLog entry = entry(9L);
        ReflectionTestUtils.setField(entry, "incidentUuid", UUID.fromString("5f0c2b9e-3a4d-4c1b-9e7a-2d6f8b1a0c3e"));
        when(auditLog.find(null, null, null, null, null, 20, null))
                .thenReturn(new CursorPage<>(List.of(entry), null));
        when(auditLog.actorNames(List.of(7L))).thenReturn(Map.of(7L, "Ana Admin"));

        // when / then: en modo estricto, ni sobra ni falta ningún campo
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items": [{"id": 9, "occurredAt": "2026-10-28T10:00:00Z", "actorId": 7,
                                    "actorName": "Ana Admin", "action": "CATEGORY_UPDATED",
                                    "resourceType": "CATEGORY", "resourceId": 3, "detail": "Nombre: 'A' → 'B'",
                                    "incidentUuid": "5f0c2b9e-3a4d-4c1b-9e7a-2d6f8b1a0c3e",
                                    "fromStatus": null, "toStatus": null, "relatedIncidentUuid": null}],
                         "nextPageToken": null}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void find_withoutIncident_returnsIncidentUuidAsNull() throws Exception {
        // given: spec frontend/022
        when(auditLog.find(null, null, null, null, null, 20, null))
                .thenReturn(new CursorPage<>(List.of(entry(9L)), null));
        when(auditLog.actorNames(List.of(7L))).thenReturn(Map.of(7L, "Ana Admin"));

        // when / then
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"items": [{"id": 9, "occurredAt": "2026-10-28T10:00:00Z", "actorId": 7,
                                    "actorName": "Ana Admin", "action": "CATEGORY_UPDATED",
                                    "resourceType": "CATEGORY", "resourceId": 3, "detail": "Nombre: 'A' → 'B'",
                                    "incidentUuid": null, "fromStatus": null, "toStatus": null,
                                    "relatedIncidentUuid": null}],
                         "nextPageToken": null}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void find_returnsTheOtherIncidentOfAMerge() throws Exception {
        // given: spec lifecycle/030, criterio 2
        AuditLog merged = entry(9L);
        ReflectionTestUtils.setField(merged, "relatedIncidentUuid",
                UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e"));
        when(auditLog.find(null, null, null, null, null, 20, null))
                .thenReturn(new CursorPage<>(List.of(merged), null));

        // when / then
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].relatedIncidentUuid").value("0f8fad5b-d9cb-469f-a165-70867728950e"));
    }

    @Test
    void find_returnsTheStatusesOfAStatusChangeAndNullOtherwise() throws Exception {
        // given: spec lifecycle/027, criterio 20
        AuditLog closed = entry(9L);
        ReflectionTestUtils.setField(closed, "fromStatus", "RESOLVED");
        ReflectionTestUtils.setField(closed, "toStatus", "CLOSED");
        when(auditLog.find(null, null, null, null, null, 20, null))
                .thenReturn(new CursorPage<>(List.of(closed, entry(8L)), null));

        // when / then
        mvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].fromStatus").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].toStatus").value("CLOSED"))
                .andExpect(jsonPath("$.items[1].fromStatus").value(nullValue()))
                .andExpect(jsonPath("$.items[1].toStatus").value(nullValue()));
    }

    @Test
    void find_passesFiltersAndPagingToTheService() throws Exception {
        // given
        when(auditLog.find(any(), any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(new CursorPage<>(List.of(), null));

        // when
        mvc.perform(get(PATH).param("resourceType", "CATEGORY").param("resourceId", "3").param("actorId", "7")
                        .param("from", "2026-10-01T00:00:00Z").param("to", "2026-11-01T00:00:00Z")
                        .param("pageSize", "5").param("pageToken", "token"))
                .andExpect(status().isOk());

        // then
        verify(auditLog).find(eq("CATEGORY"), eq(3L), eq(7L), eq(Instant.parse("2026-10-01T00:00:00Z")),
                eq(Instant.parse("2026-11-01T00:00:00Z")), eq(5), eq("token"));
    }

    @Test
    void find_withResourceIdWithoutResourceType_returns422() throws Exception {
        // when / then: criterio 10
        mvc.perform(get(PATH).param("resourceId", "3"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].message").value("resourceId necesita resourceType"));
    }

    @Test
    void find_withFromAfterTo_returns422() throws Exception {
        // when / then: criterio 10
        mvc.perform(get(PATH).param("from", "2026-11-01T00:00:01Z").param("to", "2026-11-01T00:00:00Z"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].message").value("from no puede ser posterior a to"));
    }

    @Test
    void find_withFromEqualToTo_isValid() throws Exception {
        // given: el rango [from, to) está vacío, pero no es un error
        when(auditLog.find(any(), any(), any(), any(), any(), anyInt(), any()))
                .thenReturn(new CursorPage<>(List.of(), null));

        // when / then
        mvc.perform(get(PATH).param("from", "2026-11-01T00:00:00Z").param("to", "2026-11-01T00:00:00Z"))
                .andExpect(status().isOk());
    }

    @Test
    void find_withPageSizeOutOfRange_returns422() throws Exception {
        // when / then: criterio 10
        mvc.perform(get(PATH).param("pageSize", "0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));
        mvc.perform(get(PATH).param("pageSize", "101"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void find_withUnreadablePageToken_returns400() throws Exception {
        // given
        when(auditLog.find(null, null, null, null, null, 20, "basura"))
                .thenThrow(new PageCursor.InvalidPageTokenException("basura"));

        // when / then: criterio 10
        mvc.perform(get(PATH).param("pageToken", "basura"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGE_TOKEN"));
    }

    @Test
    void find_withoutTokenOrAdmin_returns401Or403() throws Exception {
        // given
        when(auditLog.find(isNull(), isNull(), eq(1L), isNull(), isNull(), anyInt(), isNull()))
                .thenThrow(new UnauthenticatedException());
        when(auditLog.find(isNull(), isNull(), eq(2L), isNull(), isNull(), anyInt(), isNull()))
                .thenThrow(new ForbiddenException());

        // when / then: criterio 11
        mvc.perform(get(PATH).param("actorId", "1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get(PATH).param("actorId", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // En el test, AuditLog se construye con su constructor protegido
    private static AuditLog entry(Long id) {
        AuditLog entry = BeanUtils.instantiateClass(AuditLog.class);
        ReflectionTestUtils.setField(entry, "id", id);
        ReflectionTestUtils.setField(entry, "eventId", UUID.randomUUID());
        ReflectionTestUtils.setField(entry, "occurredAt", Instant.parse("2026-10-28T10:00:00Z"));
        ReflectionTestUtils.setField(entry, "actorId", 7L);
        ReflectionTestUtils.setField(entry, "action", "CATEGORY_UPDATED");
        ReflectionTestUtils.setField(entry, "resourceType", "CATEGORY");
        ReflectionTestUtils.setField(entry, "resourceId", 3L);
        ReflectionTestUtils.setField(entry, "detail", "Nombre: 'A' → 'B'");
        return entry;
    }
}
