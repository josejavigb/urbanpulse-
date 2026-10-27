package com.urbanpulse.backend.identity.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.auth.AuthService;
import com.urbanpulse.backend.identity.auth.InvalidTokenException;
import com.urbanpulse.backend.identity.auth.UnauthenticatedException;
import com.urbanpulse.backend.identity.domain.User;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UserController.class)
class UserControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @Test
    void me_withValidToken_returnsCurrentUser() throws Exception {
        // given
        User user = User.register("op@ejemplo.es", "hash", "Olga", Role.OPERATOR,
                Instant.parse("2026-10-27T09:00:00Z"));
        ReflectionTestUtils.setField(user, "id", 3L);
        when(authService.currentUser()).thenReturn(user);

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.email").value("op@ejemplo.es"))
                .andExpect(jsonPath("$.role").value("OPERATOR"));
    }

    @Test
    void me_withoutToken_returns401Unauthenticated() throws Exception {
        // given
        when(authService.currentUser()).thenThrow(new UnauthenticatedException());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void me_withInvalidToken_returns401InvalidToken() throws Exception {
        // given
        when(authService.currentUser()).thenThrow(new InvalidTokenException());

        // when / then
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }
}
