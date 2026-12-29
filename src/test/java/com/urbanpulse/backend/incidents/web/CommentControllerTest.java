package com.urbanpulse.backend.incidents.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.incidents.AddCommentCommand;
import com.urbanpulse.backend.incidents.CommentResponse;
import com.urbanpulse.backend.incidents.CommentService;
import com.urbanpulse.backend.shared.CursorPage;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CommentController.class)
class CommentControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-24T09:30:00Z");

    private static final String BODY = "La farola sigue apagada";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CommentService commentService;

    @Test
    void add_returns201WithLocationAndBody() throws Exception {
        // given
        when(commentService.add(eq(42L), any())).thenReturn(response());

        // when / then
        mvc.perform(post("/api/v1/incidents/42/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"" + BODY + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/incidents/42/comments/9"))
                .andExpect(jsonPath("$.fromReporter").value(true))
                .andExpect(jsonPath("$.reportId").doesNotExist())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.incidentId").value(42))
                .andExpect(jsonPath("$.authorId").value(1))
                .andExpect(jsonPath("$.body").value(BODY))
                .andExpect(jsonPath("$.createdAt").value("2026-10-24T09:30:00Z"));

        ArgumentCaptor<AddCommentCommand> command = ArgumentCaptor.forClass(AddCommentCommand.class);
        verify(commentService).add(eq(42L), command.capture());
        assertThat(command.getValue().body()).isEqualTo(BODY);
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void add_withInvalidBody_returns422WithoutCallingService(String json) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/incidents/42/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("body"));

        verifyNoInteractions(commentService);
    }

    private static Stream<String> invalidBodies() {
        return Stream.of(
                "{\"body\":\"\"}",
                "{\"body\":\"   \"}",
                "{}",
                "{\"body\":\"" + "a".repeat(2001) + "\"}");
    }

    @Test
    void add_withEmptyRequestBody_returns400WithoutCallingService() throws Exception {
        // when / then: sin cuerpo no hay nada que validar, la petición no se puede interpretar
        mvc.perform(post("/api/v1/incidents/42/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        verifyNoInteractions(commentService);
    }

    @Test
    void add_withExactly2000Chars_returns201() throws Exception {
        // given
        String body = "a".repeat(2000);
        when(commentService.add(eq(42L), any())).thenReturn(response());

        // when / then
        mvc.perform(post("/api/v1/incidents/42/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"" + body + "\"}"))
                .andExpect(status().isCreated());

        verify(commentService).add(eq(42L), eq(new AddCommentCommand(body)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"pageSize=0", "pageSize=101"})
    void list_withInvalidParams_returns422WithoutCallingService(String query) throws Exception {
        // when / then
        mvc.perform(get("/api/v1/incidents/42/comments?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("pageSize"));

        verifyNoInteractions(commentService);
    }

    @Test
    void list_withDefaults_passesPageSize20AndNullToken() throws Exception {
        // given
        when(commentService.findForIncident(42L, 20, null))
                .thenReturn(new CursorPage<>(List.of(response()), null));

        // when / then
        mvc.perform(get("/api/v1/incidents/42/comments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(9))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());

        verify(commentService).findForIncident(42L, 20, null);
    }

    private static CommentResponse response() {
        return new CommentResponse(9L, 42L, 1L, BODY, NOW, true);
    }
}
