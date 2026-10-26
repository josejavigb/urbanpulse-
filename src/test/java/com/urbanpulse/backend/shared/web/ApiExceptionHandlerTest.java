package com.urbanpulse.backend.shared.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.shared.DomainException;
import org.junit.jupiter.api.Test;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@WebMvcTest(ApiExceptionHandlerTest.ErrorTestController.class)
@Import(ApiExceptionHandlerTest.ErrorTestController.class)
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mvc;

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

    /**
     * Controlador solo de test que lanza cada tipo de error. Al estar anidado en un test, el escaneo de
     * componentes de la aplicación lo ignora; aquí se registra con @Import.
     */
    @RestController
    @RequestMapping("/test/errors")
    static class ErrorTestController {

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
