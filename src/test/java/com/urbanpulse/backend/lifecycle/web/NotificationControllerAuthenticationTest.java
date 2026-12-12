package com.urbanpulse.backend.lifecycle.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.lifecycle.domain.Notification;
import com.urbanpulse.backend.lifecycle.domain.NotificationRepository;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El 401 de verdad (spec lifecycle/003, contrato): sin @MockitoBean de CurrentUserService, el que responde es el
 * JwtCurrentUserService real de identity, que lee la cabecera Authorization. Así ningún simulacro deja pasar la
 * petición sin token. Una notificación sin token no se marca como leída.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotificationControllerAuthenticationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private NotificationRepository repository;

    @Test
    void listMine_withoutToken_returns401() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/notifications"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void listMine_withDateFilterButWithoutToken_returns401() throws Exception {
        // when / then (spec lifecycle/019, criterio 12)
        mvc.perform(get("/api/v1/notifications?createdFrom=2026-12-06&createdTo=2026-12-06"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void listMine_withMalformedToken_returns401() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/notifications").header("Authorization", "Bearer no-es-un-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void countMyUnread_withoutToken_returns401ProblemDetail() throws Exception {
        // when / then (spec lifecycle/009, criterio 5)
        mvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void countMyUnread_withMalformedToken_returns401ProblemDetail() throws Exception {
        // when / then (criterio 5)
        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", "Bearer no-es-un-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void markRead_withoutToken_returns401AndLeavesItUnread() throws Exception {
        // given
        Notification saved = repository.save(Notification.create(95_001L, 42L, "Mensaje", "CommentAdded:95001",
                Instant.parse("2026-10-29T10:00:00Z")));

        // when / then
        mvc.perform(post("/api/v1/notifications/" + saved.getId() + ":read"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(repository.findById(saved.getId())).hasValueSatisfying(n -> assertThat(n.isRead()).isFalse());
    }
}
