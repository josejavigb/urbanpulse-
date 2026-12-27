package com.urbanpulse.backend.lifecycle.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.urbanpulse.backend.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Cada operación de lifecycle documenta en el contrato los errores de su spec que el código produce, con cuerpo
 * ProblemDetail (spec lifecycle/007, criterio 1). Las expectativas son la tabla "Errores por operación" de la spec.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LifecycleOpenApiErrorsIntegrationTest {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_DETAIL_REF = "#/components/schemas/ProblemDetail";

    private static final List<String> UNAUTHORIZED = List.of("UNAUTHENTICATED", "INVALID_TOKEN");
    private static final List<String> FORBIDDEN = List.of("FORBIDDEN");
    private static final List<String> INCIDENT_NOT_FOUND = List.of("INCIDENT_NOT_FOUND");
    private static final List<String> STATUS_CONFLICT = List.of("INVALID_STATUS_TRANSITION", "INCIDENT_LOCKED");
    private static final List<String> VALIDATION = List.of("VALIDATION_ERROR");
    private static final List<String> MALFORMED = List.of("MALFORMED_REQUEST");
    private static final List<String> MALFORMED_OR_PAGE_TOKEN = List.of("MALFORMED_REQUEST", "INVALID_PAGE_TOKEN");

    @Autowired
    private MockMvc mvc;

    private DocumentContext apiDocs;

    @BeforeEach
    void loadApiDocs() throws Exception {
        String json = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        apiDocs = JsonPath.parse(json);
    }

    static Stream<Arguments> operations() {
        Map<String, List<String>> statusAction = Map.of(
                "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND,
                "409", STATUS_CONFLICT, "422", VALIDATION);
        Map<String, List<String>> statusActionWithoutBody = Map.of(
                "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND, "409", STATUS_CONFLICT);
        Map<String, List<String>> staffHistory = Map.of(
                "400", MALFORMED_OR_PAGE_TOKEN, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND,
                "422", VALIDATION);
        return Stream.of(
                Arguments.of("post", "/api/v1/incidents/{id}:validate", statusAction),
                Arguments.of("post", "/api/v1/incidents/{id}:reject", statusAction),
                Arguments.of("post", "/api/v1/incidents/{id}:request-info", statusAction),
                Arguments.of("post", "/api/v1/incidents/{id}:start", statusActionWithoutBody),
                Arguments.of("post", "/api/v1/incidents/{id}:resolve", statusAction),
                Arguments.of("post", "/api/v1/incidents/{id}:return", statusAction),
                Arguments.of("post", "/api/v1/incidents/{id}:close", statusActionWithoutBody),
                Arguments.of("post", "/api/v1/incidents/{id}:reopen", statusAction),
                // spec lifecycle/016
                Arguments.of("post", "/api/v1/incidents/{id}:confirm", statusActionWithoutBody),
                // el 403 es el del auditor (spec lifecycle/023)
                Arguments.of("get", "/api/v1/incidents/{id}/status-changes", Map.of(
                        "400", MALFORMED_OR_PAGE_TOKEN, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND,
                        "422", VALIDATION)),
                Arguments.of("get", "/api/v1/incidents/{id}/available-actions", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "404", INCIDENT_NOT_FOUND)),
                Arguments.of("post", "/api/v1/incidents/{id}:assign", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND,
                        "409", List.of("INVALID_STATUS_TRANSITION", "ASSIGNMENT_CONFLICT", "INCIDENT_LOCKED"),
                        "422", List.of("VALIDATION_ERROR", "INVALID_DEPARTMENT", "INVALID_TECHNICIAN", "INVALID_TEAM"))),
                Arguments.of("get", "/api/v1/incidents/{id}/assignments", staffHistory),
                Arguments.of("get", "/api/v1/notifications", Map.of(
                        "400", MALFORMED_OR_PAGE_TOKEN, "401", UNAUTHORIZED, "422", VALIDATION)),
                Arguments.of("post", "/api/v1/notifications/{id}:read", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "404", List.of("NOTIFICATION_NOT_FOUND"))),
                Arguments.of("post", "/api/v1/incidents/{id}:set-priority", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN,
                        "404", INCIDENT_NOT_FOUND,
                        "409", List.of("PRIORITY_UNCHANGED", "INCIDENT_NOT_ACCEPTING_PRIORITY", "INCIDENT_LOCKED"),
                        // spec lifecycle/012: los dos 422 de la sugerencia
                        "422", List.of("VALIDATION_ERROR", "PRIORITY_SUGGESTION_UNAVAILABLE",
                                "PRIORITY_SUGGESTION_MISMATCH"))),
                Arguments.of("get", "/api/v1/incidents/{id}/priority-changes", staffHistory),
                // spec lifecycle/012
                Arguments.of("get", "/api/v1/incidents/{id}/priority-suggestion", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN, "404", INCIDENT_NOT_FOUND)),
                Arguments.of("get", "/api/v1/priority-suggestions", Map.of("401", UNAUTHORIZED, "403", FORBIDDEN)),
                Arguments.of("get", "/api/v1/notification-preferences", Map.of("401", UNAUTHORIZED)),
                Arguments.of("put", "/api/v1/notification-preferences", Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "422", VALIDATION)));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("operations")
    void operation_documentsExactlyItsSpecErrorsAsProblemDetail(
            String method, String path, Map<String, List<String>> expectedErrors) {
        assertDocumentsExactly(method, path, List.of("200"), expectedErrors);
    }

    // Las operaciones que no responden solo 200 (spec lifecycle/012, "Contrato")
    static Stream<Arguments> operationsWithOtherSuccess() {
        return Stream.of(
                Arguments.of("put", "/api/v1/priority-suggestions/{categoryId}", List.of("200", "201"), Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN,
                        "422", List.of("VALIDATION_ERROR", "INVALID_CATEGORY"))),
                Arguments.of("delete", "/api/v1/priority-suggestions/{categoryId}", List.of("204"), Map.of(
                        "400", MALFORMED, "401", UNAUTHORIZED, "403", FORBIDDEN,
                        "404", List.of("PRIORITY_SUGGESTION_NOT_FOUND"))));
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("operationsWithOtherSuccess")
    void operationWithOtherSuccess_documentsExactlyItsSpecErrorsAsProblemDetail(
            String method, String path, List<String> successCodes, Map<String, List<String>> expectedErrors) {
        assertDocumentsExactly(method, path, successCodes, expectedErrors);
    }

    private void assertDocumentsExactly(String method, String path, List<String> successCodes,
                                        Map<String, List<String>> expectedErrors) {
        // given: la operación en el contrato generado
        Map<String, Map<String, Object>> responses = apiDocs.read(
                "$.paths['" + path + "']." + method + ".responses");

        // then: conserva sus respuestas de éxito y documenta exactamente los errores de la tabla de la spec
        assertThat(responses).containsKeys(successCodes.toArray(String[]::new));
        assertThat(responses.keySet().stream().filter(code -> !successCodes.contains(code)))
                .containsExactlyInAnyOrderElementsOf(expectedErrors.keySet());

        // and: cada error tiene cuerpo ProblemDetail y nombra sus code en la descripción
        expectedErrors.forEach((httpStatus, codes) -> {
            String base = "$.paths['" + path + "']." + method + ".responses['" + httpStatus + "']";
            Map<String, Object> content = apiDocs.read(base + ".content");
            assertThat(content).as("%s %s %s", method, path, httpStatus).containsOnlyKeys(PROBLEM_JSON);
            assertThat(apiDocs.read(base + ".content['" + PROBLEM_JSON + "'].schema.$ref", String.class))
                    .isEqualTo(PROBLEM_DETAIL_REF);
            assertThat(apiDocs.read(base + ".description", String.class)).contains(codes);
        });
    }

    @Test
    void apiDocs_publishProblemDetailSchema() {
        // when / then: el componente al que apuntan los errores existe
        Map<String, Object> schema = apiDocs.read("$.components.schemas.ProblemDetail");
        assertThat(schema).isNotEmpty();
    }
}
