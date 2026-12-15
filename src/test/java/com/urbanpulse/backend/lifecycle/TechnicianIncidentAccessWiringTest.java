package com.urbanpulse.backend.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.incidents.TechnicianIncidentAccess;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Contexto completo de la aplicación (spec incidents/011, "Despliegue"): el ámbito del técnico que se inyecta es el de
 * lifecycle y no el que cierra por defecto. Si la implementación de lifecycle dejara de registrarse, el bean de
 * incidents cerraría el acceso sin ningún error y los técnicos dejarían de ver incidencias en silencio.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TechnicianIncidentAccessWiringTest {

    @Autowired
    private TechnicianIncidentAccess access;

    @Test
    void injectedTechnicianAccess_fullContext_isTheLifecycleBeanNotTheClosedFallback() {
        // when
        Class<?> registered = AopUtils.getTargetClass(access);

        // then: es el de lifecycle, y por tanto no el que cierra por defecto (ClosedTechnicianIncidentAccess, interno de incidents)
        assertThat(registered).isEqualTo(AssignmentTechnicianIncidentAccess.class);
    }
}
