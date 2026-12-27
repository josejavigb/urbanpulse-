package com.urbanpulse.audit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.audit.AuditEventController;
import com.urbanpulse.audit.AuditEventIngestion;
import com.urbanpulse.audit.TestTokens;
import io.jsonwebtoken.Jwts;
import java.io.IOException;
import java.net.URI;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest({AuditReaderInterceptorWebTest.ProbeController.class, AuditEventController.class})
@Import({ServiceKeyFilter.class, RequestIdFilter.class, ProblemDetailHandler.class,
        AuditReaderInterceptorWebTest.ProbeController.class})
class AuditReaderInterceptorWebTest {

    private static final AtomicInteger CALLS = new AtomicInteger();

    // Clave pública RSA de 1024 bits, corta a propósito: el servicio tiene que rechazarla
    private static final String SHORT_RSA_PUBLIC_KEY =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDUlBA4RAfiFYiZjCTDBv2usJmgBSHjL/wSvBHHnZP5eCzdJIWR"
                    + "WixBqtspCsqnbehsIVE7Do40u6g2JLrtMKKoYzrZh4agUxAUBvTCaKBInvJxLDnk8qW+W9r9K8fm9irQPwRyVwC6"
                    + "CBuVLC6atFjSFeAr03nZldozjGFflOJwfwIDAQAB";

    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) {
        registry.add("audit.jwt-public-key", TestTokens::publicKey);
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuditEventIngestion ingestion;

    @BeforeEach
    void resetCalls() {
        CALLS.set(0);
    }

    private ResultActions read(String authorization) throws Exception {
        return mockMvc.perform(get("/api/probe").header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private void assertRejected(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
        assertThat(CALLS.get()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUDITOR", "ADMIN"})
    void readersPass(String role) throws Exception {
        read("Bearer " + TestTokens.token(role)).andExpect(status().isOk());
        assertThat(CALLS.get()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CITIZEN", "OPERATOR", "TECHNICIAN"})
    void otherRolesGive403(String role) throws Exception {
        assertRejected(read("Bearer " + TestTokens.token(role)), 403, "FORBIDDEN");
    }

    @Test
    void bearerSchemeIgnoresCase() throws Exception {
        read("bearer " + TestTokens.token("AUDITOR")).andExpect(status().isOk());
    }

    @Test
    void missingTokenGives401() throws Exception {
        assertRejected(mockMvc.perform(get("/api/probe")), 401, "UNAUTHENTICATED");
        assertRejected(read("  "), 401, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Basic dXNlcjpwYXNz", "Bearer", "Bearer no-es-un-token"})
    void badHeaderGives401InvalidToken(String authorization) throws Exception {
        assertRejected(read(authorization), 401, "INVALID_TOKEN");
    }

    @Test
    void unsignedTokenGives401() throws Exception {
        assertRejected(read("Bearer " + TestTokens.unsigned("ADMIN").compact()), 401, "INVALID_TOKEN");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/%61pi/probe", "/api;x=1/probe", "/api/probe;x=1", "/api/no-existe"})
    void apiPathWrittenAnotherWayIsStillProtected(String path) throws Exception {
        assertRejected(mockMvc.perform(get(URI.create(path))), 401, "UNAUTHENTICATED");
    }

    @Test
    void serviceKeyDoesNotOpenTheApi() throws Exception {
        assertRejected(mockMvc.perform(get("/api/probe").header("X-Service-Key", "test-service-key")),
                401, "UNAUTHENTICATED");
    }

    @Test
    void userTokenDoesNotOpenTheInternalRoute() throws Exception {
        mockMvc.perform(post("/internal/v1/audit-events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":\"11111111-1111-1111-1111-111111111111\",\"type\":\"X\","
                                + "\"version\":1,\"occurredAt\":\"2026-12-01T10:00:00Z\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SERVICE_KEY"));
        verifyNoInteractions(ingestion);
    }

    // Con el application.yml real; la propiedad de sistema tapa la variable de quien lanza los tests
    @Test
    void contextFailsToStartWithoutPublicKey() throws IOException {
        var yaml = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        new ApplicationContextRunner()
                .withUserConfiguration(ApiSecurityConfiguration.class)
                .withSystemProperties("JWT_PUBLIC_KEY=")
                .withInitializer(context -> yaml.forEach(context.getEnvironment().getPropertySources()::addLast))
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining("Falta la variable de entorno JWT_PUBLIC_KEY"));
    }

    static Stream<Arguments> invalidKeys() throws NoSuchAlgorithmException {
        Base64.Encoder base64 = Base64.getEncoder();
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        return Stream.of(
                Arguments.of("texto que no es Base64", "clave¿secreta?"),
                Arguments.of("Base64 que no es una clave", base64.encodeToString("no soy una clave".getBytes())),
                Arguments.of("RSA de 1024 bits", SHORT_RSA_PUBLIC_KEY),
                Arguments.of("EC", base64.encodeToString(ec.generateKeyPair().getPublic().getEncoded())),
                Arguments.of("la privada",
                        base64.encodeToString(Jwts.SIG.RS256.keyPair().build().getPrivate().getEncoded())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidKeys")
    void contextFailsToStartWithAnInvalidKeyWithoutShowingIt(String name, String value) {
        new ApplicationContextRunner()
                .withUserConfiguration(ApiSecurityConfiguration.class)
                .withPropertyValues("audit.jwt-public-key=" + value)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String messages = Stream.iterate(context.getStartupFailure(), e -> e != null, Throwable::getCause)
                            .map(Throwable::toString)
                            .reduce("", (all, message) -> all + "\n" + message);
                    assertThat(messages).contains("JWT_PUBLIC_KEY")
                            .doesNotContain(value.substring(0, Math.min(value.length(), 20)));
                });
    }

    @RestController
    static class ProbeController {

        @GetMapping("/api/probe")
        String probe() {
            CALLS.incrementAndGet();
            return "ok";
        }
    }
}
