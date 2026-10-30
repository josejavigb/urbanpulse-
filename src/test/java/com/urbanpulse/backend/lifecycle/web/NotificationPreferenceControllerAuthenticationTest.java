package com.urbanpulse.backend.lifecycle.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El 401 de verdad (spec lifecycle/005, criterio 5): sin @MockitoBean de CurrentUserService responde el
 * JwtCurrentUserService real de identity. Un PUT sin token no guarda nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotificationPreferenceControllerAuthenticationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void get_withoutToken_returns401() throws Exception {
        // when / then
        mvc.perform(get("/api/v1/notification-preferences"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void put_withoutToken_returns401AndSavesNothing() throws Exception {
        // given
        int before = rows();

        // when / then
        mvc.perform(put("/api/v1/notification-preferences").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\": true}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(rows()).isEqualTo(before);
    }

    private int rows() {
        return jdbc.queryForObject("select count(*) from notification_preferences", Integer.class);
    }
}
