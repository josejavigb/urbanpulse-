package com.urbanpulse.backend.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import com.jayway.jsonpath.JsonPath;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(ApiExceptionHandlerTest.ErrorTestController.class)
@Import(ApiExceptionHandlerTest.ErrorTestController.class)
@ExtendWith(OutputCaptureExtension.class)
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

    @Test
    void invalidBody_returns422WithOneErrorPerField() throws Exception {
        // when / then
        mvc.perform(post("/test/errors/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \" \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("La petición tiene datos no válidos"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')].message").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field == 'size')].message").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"size=0", "size=101"})
    void paramOutOfRange_returns422WithParameterName(String query) throws Exception {
        // when / then
        mvc.perform(get("/test/errors/params?" + query))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void brokenJson_returns400MalformedRequest() throws Exception {
        // when / then
        mvc.perform(post("/test/errors/body").contentType(MediaType.APPLICATION_JSON).content("{\"title\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/test/errors/params?size=abc", "/test/errors/params", "/test/errors/path/abc"})
    void wrongTypeOrMissingParam_returns400MalformedRequest(String uri) throws Exception {
        // when / then
        mvc.perform(get(uri))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void unexpectedException_returns500WithoutInternalDetails(CapturedOutput output) throws Exception {
        // when / then
        mvc.perform(get("/test/errors/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Error interno del servidor"))
                .andExpect(content().string(not(containsString("dato-secreto"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))));

        // then: la traza sí queda en el log
        assertThat(output).contains("Error no previsto", "java.lang.IllegalStateException: dato-secreto");
    }

    @Test
    void errorResponse_requestIdInBodyMatchesHeader() throws Exception {
        // when
        MvcResult result = mvc.perform(get("/test/errors/domain"))
                .andExpect(status().isConflict())
                .andReturn();

        // then
        String header = result.getResponse().getHeader("X-Request-ID");
        assertThat(header).isNotBlank();
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.requestId")).isEqualTo(header);
    }

    @Test
    void unexpectedException_logLineCarriesRequestId(CapturedOutput output) throws Exception {
        // when / then
        mvc.perform(get("/test/errors/unexpected").header("X-Request-ID", "req-500-test"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("X-Request-ID", "req-500-test"))
                .andExpect(jsonPath("$.requestId").value("req-500-test"));
        assertThat(output).contains("[req-500-test]");
    }

    @Test
    void springServerError_returns500AndLogsTrace(CapturedOutput output) throws Exception {
        // when / then: un 5xx que trata Spring (no pasa por el manejador genérico) también queda en el log
        mvc.perform(get("/test/errors/not-writable"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
        assertThat(output).contains("Error no previsto", "HttpMessageNotWritableException: no-se-puede-escribir");
    }

    @Test
    void exceptionWithLegacyResponseStatus_keepsItsStatus() throws Exception {
        // when / then: una excepción que aún no extiende DomainException no se convierte en 500
        mvc.perform(get("/test/errors/legacy"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.detail").value("Ya decidido"));
    }

    @Test
    void invalidReturnValue_returns500NotValidationError() throws Exception {
        // when / then: si lo que devuelve el servidor no cumple su restricción, la culpa no es del cliente
        mvc.perform(get("/test/errors/return-value"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void classLevelConstraint_returns422WithErrorWithoutField() throws Exception {
        // when / then
        mvc.perform(post("/test/errors/range")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\": 5, \"to\": 1}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").doesNotExist())
                .andExpect(jsonPath("$.errors[0].message").value("from debe ser menor o igual que to"));
    }

    @Test
    void renamedParam_reportsTheNameTheClientSent() throws Exception {
        // when / then
        mvc.perform(get("/test/errors/renamed?page_size=0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("page_size"));
    }

    @Test
    void responseStatusException_keepsItsStatus() throws Exception {
        // when / then: el manejador genérico no se come los errores que Spring ya sabe tratar
        mvc.perform(get("/test/errors/response-status"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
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

        @PostMapping("/body")
        void body(@Valid @RequestBody TestBody body) {
        }

        @GetMapping("/params")
        void params(@RequestParam @Min(1) @Max(100) int size) {
        }

        @GetMapping("/path/{id}")
        void path(@PathVariable Long id) {
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("dato-secreto");
        }

        @GetMapping("/not-writable")
        void notWritable() {
            throw new HttpMessageNotWritableException("no-se-puede-escribir");
        }

        @GetMapping("/legacy")
        void legacy() {
            throw new LegacyConflictException();
        }

        @GetMapping("/return-value")
        @NotNull String returnValue() {
            return null;
        }

        @PostMapping("/range")
        void range(@Valid @RequestBody TestRange range) {
        }

        @GetMapping("/renamed")
        void renamed(@RequestParam("page_size") @Min(1) int pageSize) {
        }

        @GetMapping("/response-status")
        void responseStatus() {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }

        @GetMapping("/upload")
        void upload() {
            throw new MaxUploadSizeExceededException(1024);
        }
    }

    record TestBody(@NotBlank String title, @NotNull Integer size) {
    }

    @ResponseStatus(HttpStatus.CONFLICT)
    static class LegacyConflictException extends RuntimeException {

        LegacyConflictException() {
            super("Ya decidido");
        }
    }

    @ValidRange
    record TestRange(int from, int to) {
    }

    // Restricción a nivel de clase: su error no pertenece a ningún campo
    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Constraint(validatedBy = ValidRangeValidator.class)
    @interface ValidRange {
        String message() default "from debe ser menor o igual que to";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    static class ValidRangeValidator implements ConstraintValidator<ValidRange, TestRange> {

        @Override
        public boolean isValid(TestRange range, ConstraintValidatorContext context) {
            return range.from() <= range.to();
        }
    }

    static class TestConflictException extends DomainException {

        TestConflictException() {
            super(HttpStatus.CONFLICT, "TEST_CONFLICT", "Algo no cuadra");
        }
    }
}
