package com.urbanpulse.audit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.TestTokens;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(ServiceKeyFilterWebTest.ProbeController.class)
@Import({ServiceKeyFilter.class, RequestIdFilter.class, ProblemDetailHandler.class,
        ServiceKeyFilterWebTest.ProbeController.class})
class ServiceKeyFilterWebTest {

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    private static final AtomicInteger CALLS = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void resetCalls() {
        CALLS.set(0);
    }

    @Test
    void missingKeyGives401AndControllerIsNotCalled() throws Exception {
        mockMvc.perform(get("/internal/test"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("INVALID_SERVICE_KEY"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(header().string("X-Request-ID", not(emptyString())));
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void wrongKeyGives401AndControllerIsNotCalled() throws Exception {
        mockMvc.perform(get("/internal/test").header("X-Service-Key", "otra-clave"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SERVICE_KEY"));
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void unauthorizedResponseEchoesIncomingRequestId() throws Exception {
        mockMvc.perform(get("/internal/test").header("X-Request-ID", "req-42"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-ID", "req-42"))
                .andExpect(jsonPath("$.requestId").value("req-42"));
    }

    @Test
    void correctKeyPasses() throws Exception {
        mockMvc.perform(get("/internal/test").header("X-Service-Key", "test-service-key"))
                .andExpect(status().isOk());
        assertThat(CALLS.get()).isEqualTo(1);
    }

    @Test
    void pathsOutsideInternalDoNotRequireKey() throws Exception {
        mockMvc.perform(get("/public/ping")).andExpect(status().isOk());
        mockMvc.perform(get("/internalx/ping")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/%69nternal/test", "/internal;x=1/test"})
    @Tag("regression")
    void internalPathWrittenAnotherWayStillRequiresKey(String path) throws Exception {
        mockMvc.perform(get(URI.create(path))).andExpect(status().isUnauthorized());
        assertThat(CALLS.get()).isZero();
    }

    /** Con el application.yml real: necesita que AUDIT_SERVICE_KEY no esté en el entorno de quien lanza los tests. */
    @Test
    @Tag("regression")
    void contextFailsToStartWhenTheVariableIsMissing() throws IOException {
        var yaml = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfig.class)
                .withInitializer(context -> yaml.forEach(context.getEnvironment().getPropertySources()::addLast))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void contextFailsToStartWithoutServiceKey() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfig.class);
        runner.withPropertyValues("audit.service-key=")
                .run(context -> assertThat(context).hasFailed());
        runner.run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("audit.service-key=abc")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @EnableConfigurationProperties(ServiceKeyProperties.class)
    static class PropertiesConfig {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/internal/test")
        String internal() {
            CALLS.incrementAndGet();
            return "ok";
        }

        @GetMapping("/public/ping")
        String ping() {
            return "ok";
        }

        @GetMapping("/internalx/ping")
        String lookalike() {
            return "ok";
        }
    }
}
