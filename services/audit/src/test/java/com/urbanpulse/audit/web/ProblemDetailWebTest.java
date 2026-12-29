package com.urbanpulse.audit.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.TestTokens;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(ProblemDetailWebTest.ProbeController.class)
@Import({ProblemDetailHandler.class, RequestIdFilter.class, ProblemDetailWebTest.ProbeController.class})
class ProblemDetailWebTest {

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void brokenJsonGives400MalformedRequestWithRequestId() throws Exception {
        mockMvc.perform(post("/probe").contentType(MediaType.APPLICATION_JSON).content("{no-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void invalidBodyGives422ValidationErrorWithErrors() throws Exception {
        mockMvc.perform(post("/probe").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void unexpectedExceptionGives500WithoutLeakingMessage() throws Exception {
        mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail", not(containsString("secreto-interno"))))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void validIncomingRequestIdIsEchoed() throws Exception {
        mockMvc.perform(get("/probe/boom").header("X-Request-ID", "abc-123.X_y"))
                .andExpect(header().string("X-Request-ID", "abc-123.X_y"))
                .andExpect(jsonPath("$.requestId").value("abc-123.X_y"));
    }

    @Test
    void missingRequestIdIsGenerated() throws Exception {
        mockMvc.perform(get("/probe/ok"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-ID", not(emptyString())));
    }

    @Test
    void invalidIncomingRequestIdIsReplaced() throws Exception {
        mockMvc.perform(get("/probe/ok").header("X-Request-ID", "mal id con espacios"))
                .andExpect(header().string("X-Request-ID", not("mal id con espacios")))
                .andExpect(header().string("X-Request-ID", not(emptyString())));
    }

    record ProbeRequest(@NotBlank String name) {
    }

    @RestController
    static class ProbeController {

        @PostMapping("/probe")
        void create(@Valid @RequestBody ProbeRequest request) {
        }

        @GetMapping("/probe/ok")
        String ok() {
            return "ok";
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("secreto-interno");
        }
    }
}
