package com.urbanpulse.backend.incidents.web;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanpulse.backend.incidents.IncidentLockedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Demuestra que el error de bloqueo sale por el manejador ProblemDetail compartido como 409 con su código
 * {@code INCIDENT_LOCKED}, y no como un 500 (spec incidents/007, criterio 4).
 */
@WebMvcTest(IncidentLockedProblemDetailTest.ErrorTestController.class)
@Import(IncidentLockedProblemDetailTest.ErrorTestController.class)
class IncidentLockedProblemDetailTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void incidentLocked_returns409ProblemDetailWithCode() throws Exception {
        // given: un controlador de prueba que lanza IncidentLockedException(42)

        // when / then
        mvc.perform(get("/test/incident-locked"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INCIDENT_LOCKED"))
                .andExpect(jsonPath("$.detail").value(containsString("42")));
    }

    /**
     * Controlador solo de test que lanza el error. Al estar anidado en un test, el escaneo de componentes de la
     * aplicación lo ignora; aquí se registra con @Import.
     */
    @RestController
    static class ErrorTestController {

        @GetMapping("/test/incident-locked")
        void incidentLocked() {
            throw new IncidentLockedException(42L);
        }
    }
}
