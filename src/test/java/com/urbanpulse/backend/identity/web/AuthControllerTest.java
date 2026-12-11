package com.urbanpulse.backend.identity.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.auth.EmailAlreadyRegisteredException;
import com.urbanpulse.backend.identity.auth.InvalidCredentialsException;
import com.urbanpulse.backend.identity.domain.User;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
class AuthControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-27T09:00:00Z");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @Test
    void register_withValidRequest_returns201WithLocationAndCitizen() throws Exception {
        // given
        when(authService.register(any(), any(), any())).thenReturn(citizen(7L, "ana@ejemplo.es"));

        // when / then
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ana@ejemplo.es", "contrasena-segura", "Ana Pérez")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/users/me"))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.email").value("ana@ejemplo.es"))
                .andExpect(jsonPath("$.fullName").value("Ana Pérez"))
                .andExpect(jsonPath("$.role").value("CITIZEN"))
                .andExpect(jsonPath("$.createdAt").value("2026-10-27T09:00:00Z"))
                .andExpect(jsonPath("$.teamIds.length()").value(0))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void register_normalizesEmailBeforeCallingService() throws Exception {
        // given
        when(authService.register(any(), any(), any())).thenReturn(citizen(7L, "ana@ejemplo.es"));

        // when
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("  Ana@Ejemplo.ES ", "contrasena-segura", "Ana")))
                .andExpect(status().isCreated());

        // then
        verify(authService).register("ana@ejemplo.es", "contrasena-segura", "Ana");
    }

    @Test
    void register_withEmailAlreadyRegistered_returns409() throws Exception {
        // given
        when(authService.register(any(), any(), any())).thenThrow(new EmailAlreadyRegisteredException());

        // when / then
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ana@ejemplo.es", "contrasena-segura", "Ana")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    static Stream<Arguments> invalidRegistrations() {
        return Stream.of(
                Arguments.of(body("no-es-un-correo", "contrasena-segura", "Ana"), "email"),
                Arguments.of(body("ana@ejemplo.es", "1234567", "Ana"), "password"),
                Arguments.of(body("ana@ejemplo.es", "a".repeat(73), "Ana"), "password"),
                // 40 caracteres pero 80 bytes: BCrypt la rechazaría con un 500
                Arguments.of(body("ana@ejemplo.es", "ñ".repeat(40), "Ana"), "password"),
                Arguments.of(body("ana@ejemplo.es", "contrasena-segura", " "), "fullName"),
                Arguments.of(body("ana@ejemplo.es", "contrasena-segura", "a".repeat(101)), "fullName"));
    }

    @ParameterizedTest
    @MethodSource("invalidRegistrations")
    void register_withInvalidField_returns422WithThatField(String json, String field) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field));

        verifyNoInteractions(authService);
    }

    @Test
    void register_withPasswordOf72BytesWithMultibyteChars_isAccepted() throws Exception {
        // given: 36 "ñ" son justo 72 bytes
        when(authService.register(any(), any(), any())).thenReturn(citizen(7L, "ana@ejemplo.es"));

        // when / then
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("ana@ejemplo.es", "ñ".repeat(36), "Ana")))
                .andExpect(status().isCreated());
    }

    @Test
    void register_withEveryFieldInvalid_returns422WithOneErrorPerField() throws Exception {
        // when / then
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors.length()").value(3));
    }

    @Test
    void register_withBrokenJson_returns400() throws Exception {
        // when / then
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"email\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void login_withValidCredentials_returns200WithBearerToken() throws Exception {
        // given
        when(authService.login("ana@ejemplo.es", "contrasena-segura")).thenReturn("token-firmado");

        // when / then
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\" Ana@Ejemplo.es\",\"password\":\"contrasena-segura\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("token-firmado"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(3600));
    }

    @Test
    void login_withInvalidCredentials_returns401() throws Exception {
        // given
        when(authService.login(any(), any())).thenThrow(new InvalidCredentialsException());

        // when / then
        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ana@ejemplo.es\",\"password\":\"mala\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Correo o contraseña incorrectos"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"password\":\"contrasena-segura\"}|email",
            "{\"email\":\"ana@ejemplo.es\"}|password",
            "{\"email\":\" \",\"password\":\"x\"}|email"})
    void login_withMissingField_returns422(String json, String field) throws Exception {
        // when / then
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));

        verifyNoInteractions(authService);
    }

    static String body(String email, String password, String fullName) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"fullName\":\"" + fullName + "\"}";
    }

    private static User citizen(Long id, String email) {
        User user = User.register(email, "hash", "Ana Pérez", Role.CITIZEN, NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
