package com.urbanpulse.backend.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.incidents.AttachmentNotFoundException;
import com.urbanpulse.backend.incidents.AttachmentTypeNotAllowedException;
import com.urbanpulse.backend.incidents.IncidentNotAcceptingAttachmentsException;
import com.urbanpulse.backend.incidents.IncidentNotAcceptingCommentsException;
import com.urbanpulse.backend.incidents.IncidentNotFoundException;
import com.urbanpulse.backend.incidents.IncidentStatus;
import com.urbanpulse.backend.incidents.InvalidStatusTransitionException;
import com.urbanpulse.backend.shared.DomainException;
import com.urbanpulse.backend.shared.PageCursor;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@WebMvcTest(ApiExceptionHandlerTest.ErrorTestController.class)
@Import(ApiExceptionHandlerTest.ErrorTestController.class)
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ErrorTestController controller;

    @Test
    void domainException_returnsProblemDetailWithItsStatusAndCode() throws Exception {
        // when / then
        mvc.perform(get("/test/errors/domain"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Algo no cuadra"))
                .andExpect(jsonPath("$.instance").value("/test/errors/domain"))
                .andExpect(jsonPath("$.code").value("TEST_CONFLICT"));
    }

    @Test
    void unknownRoute_returns404NotFound() throws Exception {
        mvc.perform(get("/test/errors/no-existe"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/test/errors/no-existe"));
    }

    @Test
    void unsupportedMethod_returns405MethodNotAllowed() throws Exception {
        mvc.perform(post("/test/errors/domain"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unsupportedContentType_returns415UnsupportedMediaType() throws Exception {
        mvc.perform(post("/test/errors/json").contentType(MediaType.TEXT_PLAIN).content("hola"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void uploadTooLarge_returns413PayloadTooLarge() throws Exception {
        mvc.perform(get("/test/errors/upload"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    static Stream<Arguments> existingDomainExceptions() {
        return Stream.of(
                Arguments.of(new IncidentNotFoundException(7L), 404, "INCIDENT_NOT_FOUND"),
                Arguments.of(new AttachmentNotFoundException(7L), 404, "ATTACHMENT_NOT_FOUND"),
                Arguments.of(new InvalidStatusTransitionException(IncidentStatus.REPORTED, IncidentStatus.CLOSED),
                        409, "INVALID_STATUS_TRANSITION"),
                Arguments.of(new IncidentNotAcceptingAttachmentsException(7L, IncidentStatus.CLOSED),
                        409, "INCIDENT_NOT_ACCEPTING_ATTACHMENTS"),
                Arguments.of(new IncidentNotAcceptingCommentsException(7L, IncidentStatus.CLOSED),
                        409, "INCIDENT_NOT_ACCEPTING_COMMENTS"),
                Arguments.of(new AttachmentTypeNotAllowedException("text/plain"), 422, "ATTACHMENT_TYPE_NOT_ALLOWED"),
                Arguments.of(new PageCursor.InvalidPageTokenException("abc"), 400, "INVALID_PAGE_TOKEN"));
    }

    @ParameterizedTest
    @MethodSource("existingDomainExceptions")
    void existingDomainException_keepsItsStatusAndCode(DomainException exception, int status, String code)
            throws Exception {
        // given
        assertThat(exception.getClass().isAnnotationPresent(ResponseStatus.class)).isFalse();
        controller.toThrow = exception;

        // when / then
        mvc.perform(get("/test/errors/thrown"))
                .andExpect(status().is(status))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").value(exception.getMessage()));
    }

    /**
     * Controlador solo de test que lanza cada tipo de error. Al estar anidado en un test, el escaneo de
     * componentes de la aplicación lo ignora; aquí se registra con @Import.
     */
    @RestController
    @RequestMapping("/test/errors")
    static class ErrorTestController {

        RuntimeException toThrow;

        @GetMapping("/thrown")
        void thrown() {
            throw toThrow;
        }

        @GetMapping("/domain")
        void domain() {
            throw new TestConflictException();
        }

        @PostMapping(path = "/json", consumes = MediaType.APPLICATION_JSON_VALUE)
        void json(@RequestBody String body) {
        }

        @GetMapping("/upload")
        void upload() {
            throw new MaxUploadSizeExceededException(1024);
        }
    }

    static class TestConflictException extends DomainException {

        TestConflictException() {
            super(HttpStatus.CONFLICT, "TEST_CONFLICT", "Algo no cuadra");
        }
    }
}
